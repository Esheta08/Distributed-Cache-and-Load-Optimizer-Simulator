package loadbalancer;

import metrics.Metrics;
import model.Request;
import model.Server;
import monitoring.ServerSnapshot;
import monitoring.SystemMonitor;
import queue.RequestQueue;
import routing.Dijkstra;
import routing.Graph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Routes each request to a server picked by a {@link BalancingStrategy}.
 *
 * The balancer does not know which servers are up. It learns it the way a real one does:
 * periodic health checks, and requests that fail. Each server has a {@link CircuitBreaker};
 * only servers whose breaker allows traffic are offered to the strategy. A request that reaches
 * a dead server costs the network hop, counts as a failed attempt and is re-routed to another
 * server straight away.
 */
public class LoadBalancer {

    static final int MAX_RETRIES = 3;
    static final long RETRY_BACKOFF_MILLIS = 200;

    // Read on every request, written only when servers are added: copy-on-write needs no lock.
    private final List<Server> serverList = new CopyOnWriteArrayList<>();
    private final Map<Integer, CircuitBreaker> breakers = new ConcurrentHashMap<>();
    private final Map<Integer, ScheduledFuture<?>> pendingRecoveries = new ConcurrentHashMap<>();

    // origin node -> (node -> shortest distance). The network is static, so this is computed once.
    private final Map<Integer, Map<Integer, Integer>> distanceTable;

    private final RequestQueue requestQueue;
    private final Metrics stats;
    private final double failureProbability;
    private final long recoveryMillis;
    private final Random failureRandom;
    private final HealthSettings health;
    private final ScheduledExecutorService scheduler;

    private volatile BalancingStrategy strategy;

    /**
     * A balancer using the latency-aware strategy and default health settings.
     *
     * @param loadWeight score added per request in flight on a server (score = latency + weight x load)
     */
    public LoadBalancer(Graph network, RequestQueue queue, Metrics stats,
                        int loadWeight, double failureProbability, long recoveryMillis) {
        this(network, queue, stats, Strategy.LATENCY_AWARE.create(loadWeight),
                failureProbability, recoveryMillis, new Random(), HealthSettings.DEFAULT);
    }

    /** As the full constructor, with default health settings. */
    public LoadBalancer(Graph network, RequestQueue queue, Metrics stats, BalancingStrategy strategy,
                        double failureProbability, long recoveryMillis, Random failureRandom) {
        this(network, queue, stats, strategy, failureProbability, recoveryMillis, failureRandom,
                HealthSettings.DEFAULT);
    }

    /**
     * The network must be fully built before the balancer is created; routes are precomputed here.
     *
     * @param strategy           picks among the servers whose breaker allows traffic
     * @param failureProbability chance a server crashes right after completing a request (0 disables)
     * @param recoveryMillis     how long a crashed server stays down
     * @param failureRandom      decides crashes; seed it to make them repeatable
     * @param health             health check interval and circuit breaker settings
     */
    public LoadBalancer(Graph network, RequestQueue queue, Metrics stats, BalancingStrategy strategy,
                        double failureProbability, long recoveryMillis, Random failureRandom,
                        HealthSettings health) {
        this.requestQueue = queue;
        this.stats = stats;
        this.strategy = strategy;
        this.failureProbability = failureProbability;
        this.recoveryMillis = recoveryMillis;
        this.failureRandom = failureRandom;
        this.health = health;
        this.distanceTable = computeAllShortestPaths(network);

        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "balancer-health");
            thread.setDaemon(true);
            return thread;
        });
        if (health.checkMillis() > 0) {
            scheduler.scheduleWithFixedDelay(this::runHealthChecks,
                    health.checkMillis(), health.checkMillis(), TimeUnit.MILLISECONDS);
        }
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
        breakers.put(server.getServerId(), new CircuitBreaker(health.failureThreshold(), health.openMillis(), stats::now));
        strategy.serverAdded(server);
        serverList.add(server);
    }

    /** Switches strategy while running. Requests already being routed finish with the old one. */
    public void setStrategy(BalancingStrategy newStrategy) {
        for (Server server : serverList) {
            newStrategy.serverAdded(server);
        }
        strategy = newStrategy;
    }

    public List<Server> getServers() {
        return Collections.unmodifiableList(serverList);
    }

    /** The breaker state the balancer currently believes for a server. */
    public CircuitBreaker.State breakerState(Server server) {
        return breakers.get(server.getServerId()).state();
    }

    /**
     * Crashes a server and schedules its recovery {@code recoveryMillis} later. Does nothing if
     * the server is already down, so a pending recovery is never doubled up.
     */
    public void failServer(Server target) {
        failServer(target, true);
    }

    /**
     * Crashes a server. The balancer is not told: it finds out through health checks or failed
     * requests.
     *
     * @param autoRecover whether to bring it back after {@code recoveryMillis}; false keeps it down
     *                    until {@link #recoverServer}
     * @return true if the server was up
     */
    public boolean failServer(Server target, boolean autoRecover) {
        if (!target.fail()) {
            return false;
        }

        int id = target.getServerId();
        System.out.println("Server " + id + " FAILED!");
        SystemMonitor.logEvent("SERVER", "Server " + id + " failed"
                + (autoRecover ? "; recovering in " + recoveryMillis + " ms" : "; down until recovered by hand"));

        if (autoRecover) {
            pendingRecoveries.put(id, scheduler.schedule(() -> {
                pendingRecoveries.remove(id);
                if (target.recover()) {
                    System.out.println("Server " + id + " RECOVERED!");
                    SystemMonitor.logEvent("SERVER", "Server " + id + " is back up; waiting for the balancer to notice");
                }
            }, recoveryMillis, TimeUnit.MILLISECONDS));
        }
        return true;
    }

    /**
     * Brings a server back now (an operator action), cancelling any scheduled recovery so it
     * cannot end a later outage early. The breaker is reset: the operator vouches for the server.
     *
     * @return true if the server was down
     */
    public boolean recoverServer(Server target) {
        ScheduledFuture<?> pending = pendingRecoveries.remove(target.getServerId());
        if (pending != null) {
            pending.cancel(false);
        }
        breakers.get(target.getServerId()).reset();
        if (!target.recover()) {
            return false;
        }
        SystemMonitor.logEvent("SERVER", "Server " + target.getServerId() + " recovered by hand");
        return true;
    }

    /** Pings every server and updates its breaker. Runs on the scheduler thread. */
    void runHealthChecks() {
        for (Server server : serverList) {
            CircuitBreaker breaker = breakers.get(server.getServerId());
            if (server.isActive()) {
                if (breaker.healthCheckPassed()) {
                    SystemMonitor.logEvent("HEALTH", "Server " + server.getServerId()
                            + " passed its health check; circuit closed, back in rotation");
                }
            } else if (breaker.healthCheckFailed()) {
                SystemMonitor.logEvent("HEALTH", "Server " + server.getServerId()
                        + " failed its health check; circuit opened");
            }
        }
    }

    /** Stops health checks and pending recoveries. Servers that are down stay down. */
    public void shutdown() {
        scheduler.shutdownNow();
    }

    public void handleRequest(Request req) {
        if (serverList.isEmpty()) {
            System.out.println("No servers available!");
            return;
        }

        // An origin outside the network reaches nothing, which falls through to the retry path.
        Map<Integer, Integer> distances = distanceTable.getOrDefault(req.getOriginNode(), Map.of());
        BalancingStrategy current = strategy;

        List<BalancingStrategy.Candidate> candidates = new ArrayList<>(serverList.size());
        for (Server s : serverList) {
            Integer latency = distances.get(s.getServerId());
            // Unreachable servers stay at MAX_VALUE and are never offered to the strategy.
            if (latency != null && latency != Integer.MAX_VALUE && breakers.get(s.getServerId()).isAvailable()) {
                candidates.add(new BalancingStrategy.Candidate(s, latency));
            }
        }

        while (!candidates.isEmpty()) {
            BalancingStrategy.Candidate choice = current.choose(req, candidates);
            candidates.remove(choice);
            CircuitBreaker breaker = breakers.get(choice.server().getServerId());

            // Another worker may have claimed this server's half-open trial meanwhile.
            if (!breaker.allowRequest()) {
                continue;
            }

            Attempt attempt = attempt(req, choice, breaker);
            if (attempt != Attempt.SERVER_DOWN) {
                return;   // completed, or interrupted and counted as dropped
            }
        }

        retryLater(req);
    }

    private enum Attempt { COMPLETED, SERVER_DOWN, INTERRUPTED }

    private Attempt attempt(Request req, BalancingStrategy.Candidate choice, CircuitBreaker breaker) {
        Server server = choice.server();
        int id = server.getServerId();

        System.out.println(req + " routed to Server " + id);
        SystemMonitor.logEvent("ROUTE", req + " routed to Server " + id + " (" + choice.latencyMillis() + " ms away)");

        server.increaseLoad();
        try {
            // Simulate the network hop: the shortest-path distance, taken as milliseconds.
            // The server counts as busy meanwhile, so load-aware scoring sees in-flight hops.
            long networkStart = stats.now();
            try {
                Thread.sleep(choice.latencyMillis());
            } catch (InterruptedException e) {
                stats.recordDropped();
                Thread.currentThread().interrupt();
                return Attempt.INTERRUPTED;
            }

            if (!server.isActive()) {
                // Connection refused: the hop was wasted and the balancer learns something.
                stats.recordFailedAttempt();
                boolean opened = breaker.recordFailure();
                System.out.println(req + " failed: Server " + id + " is down");
                SystemMonitor.logEvent("HEALTH", req + " failed on Server " + id
                        + (opened ? "; circuit opened" : "; re-routing"));
                return Attempt.SERVER_DOWN;
            }

            long processingStart = stats.now();
            boolean cacheHit = server.processRequest(req.getRequestId());
            long completedAt = stats.now();
            if (breaker.recordSuccess()) {
                SystemMonitor.logEvent("HEALTH", "Trial request succeeded on Server " + id
                        + "; circuit closed, back in rotation");
            }

            // Queue wait runs from creation to the start of the successful hop, so it also covers
            // retry back-off, failed attempts and server selection; the stages add up to the total.
            long queueWait = Math.max(0, networkStart - req.getCreatedAtNanos());
            long networkTime = processingStart - networkStart;
            long processingTime = completedAt - processingStart;
            stats.recordCompletion(cacheHit, queueWait, networkTime, processingTime);

            long totalMillis = (queueWait + networkTime + processingTime) / 1_000_000;
            server.recordLatency(totalMillis);
            System.out.println((cacheHit ? "CACHE HIT" : "CACHE MISS") + " for " + req
                    + " on Server " + id + " in " + totalMillis + " ms");

            if (failureProbability > 0 && failureRandom.nextDouble() < failureProbability) {
                failServer(server, true);
            }
            return Attempt.COMPLETED;
        } finally {
            server.decreaseLoad();
        }
    }

    /** No server could take the request: back off and re-queue it, or drop it after the last retry. */
    private void retryLater(Request req) {
        System.out.println("No available server, retrying request: " + req);
        SystemMonitor.logEvent("SERVER", "No available server for " + req);

        if (req.getRetryCount() >= MAX_RETRIES) {
            stats.recordDropped();
            System.out.println("Dropping request after max retries: " + req);
            SystemMonitor.logEvent("SERVER", "Dropped " + req + " after max retries");
            return;
        }

        req.incrementRetry();
        stats.recordRetry();
        try {
            Thread.sleep(RETRY_BACKOFF_MILLIS);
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
    }

    public void displayServers() {
        System.out.println("\nServer Status:");
        for (Server s : serverList) {
            System.out.println(s + " | Breaker: " + breakerState(s));
        }
    }

    public List<ServerSnapshot> getServerSnapshots() {
        List<ServerSnapshot> snapshots = new ArrayList<>();

        for (Server s : serverList) {
            snapshots.add(new ServerSnapshot(
                    s.getServerId(),
                    s.getCurrentLoad(),
                    s.getProcessedRequests(),
                    s.getServerCacheHits(),
                    s.getServerCacheMisses(),
                    s.getLastLatencyMillis(),
                    s.getCacheOccupancy(),
                    s.getCacheCapacity(),
                    s.isActive(),
                    breakerState(s).name()));
        }

        return snapshots;
    }
}
