package simulation;

import cache.CachePolicy;
import config.SimulationConfig;
import loadbalancer.LoadBalancer;
import loadbalancer.Strategy;
import metrics.Metrics;
import model.Request;
import model.Server;
import monitoring.SystemMonitor;
import queue.RequestQueue;
import routing.Graph;

import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One complete simulation built from a {@link SimulationConfig}: network, servers with their
 * caches, load balancer, queue, request generator and worker threads. Several engines can run
 * side by side; they share nothing except the dashboard event log.
 */
public final class SimulationEngine {

    private static final AtomicInteger ENGINE_NUMBER = new AtomicInteger();

    private final SimulationConfig config;
    private final Graph network;
    private final Metrics metrics;
    private final RequestQueue queue;
    private final LoadBalancer balancer;
    private final SimulationController generator;
    private final ExecutorService workers;

    private boolean started;

    // What the operator has switched to since start; reads come from the dashboard thread.
    private volatile Strategy strategy;
    private volatile CachePolicy cachePolicy;
    private volatile int cacheCapacity;

    public SimulationEngine(SimulationConfig config) {
        this(config, new Metrics());
    }

    /** @param metrics where results are recorded; pass one with a larger latency window for long runs */
    public SimulationEngine(SimulationConfig config, Metrics metrics) {
        this.config = config;
        this.metrics = metrics;
        this.strategy = config.strategy();
        this.cachePolicy = config.cachePolicy();
        this.cacheCapacity = config.cacheCapacity();

        network = new Graph();
        for (int node : config.nodes()) {
            network.addNode(node);
        }
        for (SimulationConfig.Link link : config.links()) {
            network.addConnection(link.from(), link.to(), link.latencyMillis());
        }

        // With a seed, traffic and failures get separate but repeatable streams.
        Random trafficRandom = config.seed() != null ? new Random(config.seed()) : new Random();
        Random failureRandom = config.seed() != null ? new Random(config.seed() * 31 + 7) : new Random();

        queue = new RequestQueue(config.queueCapacity());
        balancer = new LoadBalancer(network, queue, metrics, config.strategy().create(config.loadWeight()),
                config.failureProbability(), config.recoveryMillis(), failureRandom, config.health());
        for (int nodeId : config.serverNodes()) {
            balancer.addServer(new Server(nodeId, config.cachePolicy().create(config.cacheCapacity())));
        }
        generator = new SimulationController(queue, metrics, config.clientNodes(), config.keyCount(),
                config.zipfExponent(), config.initialRatePerSecond(), trafficRandom);

        int engine = ENGINE_NUMBER.incrementAndGet();
        AtomicInteger workerNumber = new AtomicInteger();
        // Non-daemon: the workers keep the JVM alive until stop(), even with no window open.
        workers = Executors.newFixedThreadPool(config.workerThreads(), runnable ->
                new Thread(runnable, "worker-" + engine + "-" + workerNumber.incrementAndGet()));
    }

    /** Starts the generator and the workers. Call once. */
    public synchronized void start() {
        if (started) {
            throw new IllegalStateException("already started");
        }
        started = true;

        for (int i = 0; i < config.workerThreads(); i++) {
            workers.submit(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        // Blocks until work arrives: no polling, no artificial delay.
                        Request request = queue.takeNextRequest();
                        balancer.handleRequest(request);
                        System.out.println("---------------");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (RuntimeException e) {
                        e.printStackTrace();
                    }
                }
            });
        }
        generator.startSimulation();
    }

    /** Stops generating, interrupts the workers and waits briefly for them to finish. */
    public void stop() {
        generator.stopSimulation();
        workers.shutdownNow();
        balancer.shutdown();
        try {
            workers.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- Runtime controls (used by the dashboard) -------------------------------------------

    /** Switches the balancing strategy and starts the metrics afresh so the new numbers stand alone. */
    public synchronized void switchStrategy(Strategy newStrategy) {
        if (newStrategy == strategy) {
            return;
        }
        balancer.setStrategy(newStrategy.create(config.loadWeight()));
        strategy = newStrategy;
        metrics.reset();
        SystemMonitor.logEvent("SYSTEM", "Balancing strategy switched to " + newStrategy.id() + "; metrics reset");
    }

    /**
     * Gives every server a new, empty cache with this policy and size, and starts the metrics
     * afresh. Per-server hit and miss counts carry on.
     */
    public synchronized void switchCache(CachePolicy newPolicy, int newCapacity) {
        if (newCapacity < 1) {
            throw new IllegalArgumentException("cache capacity must be at least 1");
        }
        if (newPolicy == cachePolicy && newCapacity == cacheCapacity) {
            return;
        }
        for (Server server : balancer.getServers()) {
            server.replaceCache(newPolicy.create(newCapacity));
        }
        cachePolicy = newPolicy;
        cacheCapacity = newCapacity;
        metrics.reset();
        SystemMonitor.logEvent("SYSTEM", "Caches replaced: " + newPolicy.id() + ", " + newCapacity
                + " entries per server; metrics reset");
    }

    /** Crashes a server until {@link #recoverServer} is called. @return false if unknown or already down */
    public boolean killServer(int serverId) {
        return server(serverId).map(s -> balancer.failServer(s, false)).orElse(false);
    }

    /** Brings a server back now. @return false if unknown or already up */
    public boolean recoverServer(int serverId) {
        return server(serverId).map(balancer::recoverServer).orElse(false);
    }

    private Optional<Server> server(int serverId) {
        return balancer.getServers().stream().filter(s -> s.getServerId() == serverId).findFirst();
    }

    public Strategy strategy() {
        return strategy;
    }

    public CachePolicy cachePolicy() {
        return cachePolicy;
    }

    public int cacheCapacity() {
        return cacheCapacity;
    }

    /** True once {@link #stop} has finished and every worker thread has exited. */
    public boolean isTerminated() {
        return workers.isTerminated() && !generator.isGenerating();
    }

    public SimulationConfig config() {
        return config;
    }

    public Graph network() {
        return network;
    }

    public Metrics metrics() {
        return metrics;
    }

    public RequestQueue queue() {
        return queue;
    }

    public LoadBalancer balancer() {
        return balancer;
    }

    public SimulationController generator() {
        return generator;
    }
}
