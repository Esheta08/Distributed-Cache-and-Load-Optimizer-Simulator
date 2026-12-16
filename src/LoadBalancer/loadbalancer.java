package LoadBalancer;

import Metrics.metrics;
import model.server;
import model.request;
import Routing.dijikstra;
import Routing.graph;
import monitoring.ServerSnapshot;
import monitoring.SystemMonitor;
import queue.RequestQueue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class loadbalancer {

    /** How long a failed server stays down before it is brought back. */
    public static final long DEFAULT_RECOVERY_MILLIS = 5000;

    /** Chance that a server fails right after completing a request. */
    private static final double FAILURE_PROBABILITY = 0.01;

    // Read on every request, written only when servers are added: copy-on-write needs no lock.
    private final List<server> serverList = new CopyOnWriteArrayList<>();

    // origin node -> (node -> shortest distance). The network is static, so this is computed once.
    private final Map<Integer, Map<Integer, Integer>> distanceTable;

    private final RequestQueue requestQueue;
    private final metrics stats;
    private final long recoveryMillis;
    private final ScheduledExecutorService recoveryScheduler;

    /** The network must be fully built before the balancer is created; routes are precomputed here. */
    public loadbalancer(graph network, RequestQueue queue, metrics stats) {
        this(network, queue, stats, DEFAULT_RECOVERY_MILLIS);
    }

    public loadbalancer(graph network, RequestQueue queue, metrics stats, long recoveryMillis) {
        this.requestQueue = queue;
        this.stats = stats;
        this.recoveryMillis = recoveryMillis;
        this.distanceTable = computeAllShortestPaths(network);

        this.recoveryScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "server-recovery");
            thread.setDaemon(true);
            return thread;
        });
    }

    private static Map<Integer, Map<Integer, Integer>> computeAllShortestPaths(graph network) {
        dijikstra router = new dijikstra();
        Map<Integer, Map<Integer, Integer>> table = new HashMap<>();

        for (int node : network.getServers()) {
            table.put(node, Collections.unmodifiableMap(router.shortestPath(network, node)));
        }

        return Collections.unmodifiableMap(table);
    }

    public void addServer(server server) {
        serverList.add(server);
    }

    /**
     * Takes a server down and schedules its recovery exactly {@code recoveryMillis} later.
     * Does nothing if the server is already down, so a pending recovery is never doubled up.
     */
    public void failServer(server target) {
        if (!target.fail()) {
            return;
        }

        System.out.println("Server " + target.getserverID() + " FAILED!");
        SystemMonitor.logEvent("SERVER", "Server " + target.getserverID() + " failed; recovering in "
                + recoveryMillis + " ms");

        recoveryScheduler.schedule(() -> {
            target.recover();
            System.out.println("Server " + target.getserverID() + " RECOVERED!");
            SystemMonitor.logEvent("SERVER", "Server " + target.getserverID() + " recovered and is healthy again");
        }, recoveryMillis, TimeUnit.MILLISECONDS);
    }

    /** Stops the recovery scheduler. Servers that are down stay down. */
    public void shutdown() {
        recoveryScheduler.shutdownNow();
    }

    public void handleRequest(request req) {

        server chosenServer = null;
        int bestScore = Integer.MAX_VALUE;
        int chosenNetworkLatency = 0;

        if (serverList.isEmpty()) {
            System.out.println("No servers available!");
            return;
        }

        // An origin outside the network reaches nothing, which falls through to the retry path.
        Map<Integer, Integer> distances = distanceTable.getOrDefault(req.getOriginNode(), Map.of());

        for (server s : serverList) {
            if (!s.isActive()) {
                continue;
            }

            Integer latency = distances.get(s.getserverID());

            // Unreachable servers stay at MAX_VALUE; adding load to that would overflow
            // to a negative score and make the unreachable server look like the best pick.
            if (latency == null || latency == Integer.MAX_VALUE) {
                continue;
            }

            int load = s.getcurrentLoad();
            int score = latency + (load * 5);

            if (score < bestScore) {
                bestScore = score;
                chosenServer = s;
                chosenNetworkLatency = latency;
            }
        }

        if (chosenServer == null) {
            System.out.println("No active server, retrying request: " + req);
            SystemMonitor.logEvent("SERVER", "No active server available for " + req);

            if (req.getRetryCount() < 3) {
                req.incrementRetry();
                stats.recordRetry();

                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    stats.recordDropped();
                    Thread.currentThread().interrupt();
                    return;
                }

                if (!requestQueue.addRequest(req)) {
                    stats.recordDropped();
                    System.out.println("Queue full, dropping retried request: " + req);
                    SystemMonitor.logEvent("SERVER", "Dropped " + req + " on retry: queue full");
                }
            } else {
                stats.recordDropped();
                System.out.println("Dropping request after max retries: " + req);
                SystemMonitor.logEvent("SERVER", "Dropped " + req + " after max retries");
            }

            return;
        }

        System.out.println(req + " routed to Server " + chosenServer.getserverID());
        SystemMonitor.logEvent(
                "ROUTE",
                req + " routed to Server " + chosenServer.getserverID() + " with score " + bestScore);

        chosenServer.increaseLoad();

        try {
            // Simulate the network hop: the shortest-path distance, taken as milliseconds.
            // The server counts as busy meanwhile, so load-aware scoring sees in-flight hops.
            long networkStart = stats.now();
            try {
                Thread.sleep(chosenNetworkLatency);
            } catch (InterruptedException e) {
                stats.recordDropped();
                Thread.currentThread().interrupt();
                return;
            }

            long processingStart = stats.now();
            boolean cacheHit = chosenServer.processRequest(req.getRequestID());
            long completedAt = stats.now();

            // Queue wait runs from creation to the start of the hop, so it also covers retry
            // back-off and server selection; the three stages add up to the end-to-end time.
            long queueWait = Math.max(0, networkStart - req.getCreatedAtNanos());
            long networkTime = processingStart - networkStart;
            long processingTime = completedAt - processingStart;
            stats.recordCompletion(cacheHit, queueWait, networkTime, processingTime);

            long totalMillis = (queueWait + networkTime + processingTime) / 1_000_000;
            chosenServer.recordLatency(totalMillis);
            System.out.println((cacheHit ? "CACHE HIT" : "CACHE MISS") + " for " + req
                    + " on Server " + chosenServer.getserverID() + " in " + totalMillis + " ms");

            if (Math.random() < FAILURE_PROBABILITY) {
                failServer(chosenServer);
            }
        } finally {
            chosenServer.decreaseLoad();
        }
    }

    public void displayServers() {

        System.out.println("\nServer Status:");

        for (server s : serverList) {
            System.out.println(s);
        }
    }

    public List<ServerSnapshot> getServerSnapshots() {
        List<ServerSnapshot> snapshots = new ArrayList<>();

        for (server currentServer : serverList) {
            snapshots.add(new ServerSnapshot(
                    currentServer.getserverID(),
                    currentServer.getcurrentLoad(),
                    currentServer.getProcessedRequests(),
                    currentServer.getServerCacheHits(),
                    currentServer.getServerCacheMisses(),
                    currentServer.getLastLatencyMillis(),
                    currentServer.getCacheOccupancy(),
                    currentServer.getCacheCapacity(),
                    currentServer.isActive()));
        }

        return snapshots;
    }
}