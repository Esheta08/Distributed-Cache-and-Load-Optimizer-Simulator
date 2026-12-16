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
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

public class loadbalancer {

    private PriorityQueue<server> serverQueue;
    private List<server> serverList;

    private graph network;
    private dijikstra router;

    private RequestQueue requestQueue;
    private final metrics stats;

    public loadbalancer(graph network, RequestQueue queue, metrics stats) {

        this.stats = stats;

        serverQueue = new PriorityQueue<>();
        serverList = new ArrayList<>();

        this.network = network;
        this.requestQueue = queue;

        router = new dijikstra();
    }

    public synchronized void addServer(server server) {
        serverQueue.add(server);
        serverList.add(server);
    }

    public void handleRequest(request req) {

        server chosenServer = null;
        int bestScore = Integer.MAX_VALUE;
        int chosenNetworkLatency = 0;

        synchronized (this) {

            if (serverList.isEmpty()) {
                System.out.println("No servers available!");
                return;
            }

            int source = req.getOriginNode();
            Map<Integer, Integer> distances = router.shortestPath(network, source);

            for (server s : serverList) {
                if (!s.isActive()) {
                    continue;
                }

                int serverID = s.getserverID();
                Integer latency = distances.get(serverID);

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

            if (Math.random() < 0.01) {
                chosenServer.failServer();
                System.out.println("Server " + chosenServer.getserverID() + " FAILED!");
                SystemMonitor.logEvent("SERVER",
                        "Server " + chosenServer.getserverID() + " failed and entered recovery");
            }
        } finally {
            chosenServer.decreaseLoad();
        }

        synchronized (this) {
            serverQueue.remove(chosenServer);
            serverQueue.add(chosenServer);
        }
    }

    public synchronized void displayServers() {

        System.out.println("\nServer Status:");

        for (server s : serverQueue) {
            System.out.println(s);
        }
    }

    public synchronized List<ServerSnapshot> getServerSnapshots() {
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