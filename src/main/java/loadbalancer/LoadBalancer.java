package loadbalancer;

import metrics.Metrics;
import model.Server;
import model.Request;
import routing.Dijkstra;
import routing.Graph;
import monitoring.ServerSnapshot;
import monitoring.SystemMonitor;
import queue.RequestQueue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class LoadBalancer {

    // Read on every request, written only when servers are added: copy-on-write needs no lock.
    private final List<Server> serverList = new CopyOnWriteArrayList<>();

    // origin node -> (node -> shortest distance). The network is static, so this is computed once.
    private final Map<Integer, Map<Integer, Integer>> distanceTable;

    private final RequestQueue requestQueue;
    private final Metrics stats;
    private final BalancingStrategy strategy;
    private final double failureProbability;
    private final Random failureRandom;
    private final long recoveryMillis;
    private final ScheduledExecutorService recoveryScheduler;

    /**
     * A balancer using the latency-aware strategy.
     *
     * @param loadWeight score added per request in flight on a server (score = latency + weight x load)
     * @see #LoadBalancer(Graph, RequestQueue, Metrics, BalancingStrategy, double, long, Random)
     */
    public LoadBalancer(Graph network, RequestQueue queue, Metrics stats,
                        int loadWeight, double failureProbability, long recoveryMillis) {
        this(network, queue, stats, Strategy.LATENCY_AWARE.create(loadWeight),
                failureProbability, recoveryMillis, new Random());
    }

    /**
     * The network must be fully built before the balancer is created; routes are precomputed here.
     *
     * @param strategy           picks among the servers that are up and reachable
     * @param failureProbability chance a server fails right after completing a request (0 disables failures)
     * @param recoveryMillis     how long a failed server stays down
     * @param failureRandom      decides failures; seed it to make failures repeatable
     */
    public LoadBalancer(Graph network, RequestQueue queue, Metrics stats, BalancingStrategy strategy,
                        double failureProbability, long recoveryMillis, Random failureRandom) {
        this.requestQueue = queue;
        this.stats = stats;
        this.strategy = strategy;
        this.failureProbability = failureProbability;
        this.failureRandom = failureRandom;
        this.recoveryMillis = recoveryMillis;
        this.distanceTable = computeAllShortestPaths(network);

        this.recoveryScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "server-recovery");
            thread.setDaemon(true);
            return thread;
        });
    }

    private static Map<Integer, Map<Integer, Integer>> computeAllShortestPaths(Graph network) {
        Dijkstra router = new Dijkstra();
        Map<Integer, Map<Integer, Integer>> table = new HashMap<>();

        for (int node : network.getNodes()) {
            table.put(node, Collections.unmodifiableMap(router.shortestPath(network, node)));
        }

        return Collections.unmodifiableMap(table);
    }

    public void addServer(Server server) {
        strategy.serverAdded(server);
        serverList.add(server);
    }

    /**
     * Takes a server down and schedules its recovery exactly {@code recoveryMillis} later.
     * Does nothing if the server is already down, so a pending recovery is never doubled up.
     */
    public void failServer(Server target) {
        if (!target.fail()) {
            return;
        }

        System.out.println("Server " + target.getServerId() + " FAILED!");
        SystemMonitor.logEvent("SERVER", "Server " + target.getServerId() + " failed; recovering in "
                + recoveryMillis + " ms");

        recoveryScheduler.schedule(() -> {
            target.recover();
            System.out.println("Server " + target.getServerId() + " RECOVERED!");
            SystemMonitor.logEvent("SERVER", "Server " + target.getServerId() + " recovered and is healthy again");
        }, recoveryMillis, TimeUnit.MILLISECONDS);
    }

    /** Stops the recovery scheduler. Servers that are down stay down. */
    public void shutdown() {
        recoveryScheduler.shutdownNow();
    }

    public void handleRequest(Request req) {

        if (serverList.isEmpty()) {
            System.out.println("No servers available!");
            return;
        }

        // An origin outside the network reaches nothing, which falls through to the retry path.
        Map<Integer, Integer> distances = distanceTable.getOrDefault(req.getOriginNode(), Map.of());

        List<BalancingStrategy.Candidate> candidates = new ArrayList<>(serverList.size());
        for (Server s : serverList) {
            Integer latency = distances.get(s.getServerId());

            // Unreachable servers stay at MAX_VALUE and are never offered to the strategy.
            if (s.isActive() && latency != null && latency != Integer.MAX_VALUE) {
                candidates.add(new BalancingStrategy.Candidate(s, latency));
            }
        }

        if (candidates.isEmpty()) {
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

        BalancingStrategy.Candidate choice = strategy.choose(req, candidates);
        Server chosenServer = choice.server();
        int chosenNetworkLatency = choice.latencyMillis();

        System.out.println(req + " routed to Server " + chosenServer.getServerId());
        SystemMonitor.logEvent(
                "ROUTE",
                req + " routed to Server " + chosenServer.getServerId() + " (" + chosenNetworkLatency + " ms away)");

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
            boolean cacheHit = chosenServer.processRequest(req.getRequestId());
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
                    + " on Server " + chosenServer.getServerId() + " in " + totalMillis + " ms");

            if (failureProbability > 0 && failureRandom.nextDouble() < failureProbability) {
                failServer(chosenServer);
            }
        } finally {
            chosenServer.decreaseLoad();
        }
    }

    public void displayServers() {

        System.out.println("\nServer Status:");

        for (Server s : serverList) {
            System.out.println(s);
        }
    }

    public List<ServerSnapshot> getServerSnapshots() {
        List<ServerSnapshot> snapshots = new ArrayList<>();

        for (Server currentServer : serverList) {
            snapshots.add(new ServerSnapshot(
                    currentServer.getServerId(),
                    currentServer.getCurrentLoad(),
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