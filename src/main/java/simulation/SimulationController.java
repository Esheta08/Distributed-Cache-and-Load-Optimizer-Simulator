package simulation;

import config.SimulationConfig;
import metrics.Metrics;
import model.Request;
import monitoring.SystemMonitor;
import queue.RequestQueue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class SimulationController {

    private final RequestQueue queue;
    private final Metrics stats;
    private final List<Integer> originNodes;
    private final ZipfDistribution keys;
    private final Random rand;
    private final Object pauseLock;

    private volatile boolean paused;
    private volatile boolean started;
    private volatile Thread generatorThread;
    private volatile int requestsPerSecond;

    /** Keys chosen uniformly, unseeded. */
    public SimulationController(RequestQueue queue, Metrics stats, List<Integer> clientNodes,
                                int keyCount, int initialRatePerSecond) {
        this(queue, stats, clientNodes, keyCount, 0.0, initialRatePerSecond, new Random());
    }

    /**
     * @param clientNodes          network nodes requests enter from; each request picks one at random
     * @param keyCount             requests ask for keys 1..keyCount
     * @param zipfExponent         key popularity skew: 0 = uniform, larger = a few keys dominate
     * @param initialRatePerSecond starting generator rate
     * @param random               drives keys, priorities and origins; seed it to replay the same traffic
     */
    public SimulationController(RequestQueue queue, Metrics stats, List<Integer> clientNodes,
                                int keyCount, double zipfExponent, int initialRatePerSecond, Random random) {
        this.queue = queue;
        this.stats = stats;
        this.originNodes = new ArrayList<>(clientNodes);
        if (originNodes.isEmpty()) {
            throw new IllegalArgumentException("need at least one client node for requests to enter from");
        }
        if (keyCount < 1) {
            throw new IllegalArgumentException("keyCount must be at least 1");
        }
        this.rand = random;
        this.keys = new ZipfDistribution(keyCount, zipfExponent, random);
        this.pauseLock = new Object();
        this.requestsPerSecond = clampRate(initialRatePerSecond);
    }

    public void startSimulation() {
        if (started) {
            return;
        }

        started = true;

        Thread simulationThread = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    waitIfPaused();

                    int id = keys.next();
                    int priority = rand.nextInt(5) + 1;
                    // Where the request enters the network is independent of the key it asks for.
                    int origin = originNodes.get(rand.nextInt(originNodes.size()));

                    Request req = new Request(id, priority, origin, stats.now());

                    if (queue.addRequest(req)) {
                        SystemMonitor.logEvent("REQUEST", "Queued Request " + id + " with priority " + priority
                                + " from node " + origin);
                        System.out.println("Generated Request -> ID: " + id + " Priority: " + priority
                                + " Origin: " + origin);
                    } else {
                        stats.recordRejected();
                        SystemMonitor.logEvent("REQUEST", "Rejected Request " + id + ": queue full ("
                                + queue.capacity() + ")");
                        System.out.println("Queue full, rejected Request -> ID: " + id);
                    }

                    Thread.sleep(Math.max(40, 1000 / requestsPerSecond));

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }, "simulation-generator");

        simulationThread.setDaemon(true);
        generatorThread = simulationThread;
        simulationThread.start();
        SystemMonitor.logEvent("SYSTEM", "Simulation started at " + requestsPerSecond + " req/sec");
    }

    /** Stops generating for good (unlike pause). Waits up to a second for the thread to exit. */
    public void stopSimulation() {
        Thread thread = generatorThread;
        if (thread == null) {
            return;
        }
        thread.interrupt();
        try {
            thread.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void waitIfPaused() throws InterruptedException {
        synchronized (pauseLock) {
            while (paused) {
                pauseLock.wait();
            }
        }
    }

    public void pauseSimulation() {
        paused = true;
        SystemMonitor.logEvent("SYSTEM", "Simulation paused");
    }

    public void resumeSimulation() {
        synchronized (pauseLock) {
            paused = false;
            pauseLock.notifyAll();
        }
        SystemMonitor.logEvent("SYSTEM", "Simulation resumed");
    }

    public void toggleSimulation() {
        if (paused) {
            resumeSimulation();
        } else {
            pauseSimulation();
        }
    }

    /** True while the generator thread is alive (paused or not). */
    public boolean isGenerating() {
        Thread thread = generatorThread;
        return thread != null && thread.isAlive();
    }

    public boolean isPaused() {
        return paused;
    }

    public int getRequestsPerSecond() {
        return requestsPerSecond;
    }

    public void setRequestsPerSecond(int requestsPerSecond) {
        this.requestsPerSecond = clampRate(requestsPerSecond);
        SystemMonitor.logEvent("SYSTEM", "Simulation rate adjusted to " + this.requestsPerSecond + " req/sec");
    }

    private static int clampRate(int rate) {
        return Math.max(SimulationConfig.MIN_RATE, Math.min(SimulationConfig.MAX_RATE, rate));
    }
}
