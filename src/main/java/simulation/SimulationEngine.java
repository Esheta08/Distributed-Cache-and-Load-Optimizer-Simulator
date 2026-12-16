package simulation;

import config.SimulationConfig;
import loadbalancer.LoadBalancer;
import metrics.Metrics;
import model.Request;
import model.Server;
import queue.RequestQueue;
import routing.Graph;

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

    public SimulationEngine(SimulationConfig config) {
        this(config, new Metrics());
    }

    /** @param metrics where results are recorded; pass one with a larger latency window for long runs */
    public SimulationEngine(SimulationConfig config, Metrics metrics) {
        this.config = config;
        this.metrics = metrics;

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
                config.failureProbability(), config.recoveryMillis(), failureRandom);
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
