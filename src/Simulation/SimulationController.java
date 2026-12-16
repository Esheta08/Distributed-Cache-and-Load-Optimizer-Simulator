package Simulation;

import Metrics.metrics;
import model.request;
import monitoring.SystemMonitor;
import queue.RequestQueue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class SimulationController {

    private static final int MIN_RATE = 1;
    private static final int MAX_RATE = 25;

    private final RequestQueue queue;
    private final metrics stats;
    private final List<Integer> originNodes;
    private final Random rand;
    private final Object pauseLock;

    private volatile boolean paused;
    private volatile boolean started;
    private volatile int requestsPerSecond;

    /** @param clientNodes network nodes requests enter from; each request picks one at random. */
    public SimulationController(RequestQueue queue, metrics stats, List<Integer> clientNodes) {
        this.queue = queue;
        this.stats = stats;
        this.originNodes = new ArrayList<>(clientNodes);
        if (originNodes.isEmpty()) {
            throw new IllegalArgumentException("need at least one client node for requests to enter from");
        }
        this.rand = new Random();
        this.pauseLock = new Object();
        this.requestsPerSecond = 10;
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

                    int id = rand.nextInt(20) + 1;
                    int priority = rand.nextInt(5) + 1;
                    // Where the request enters the network is independent of the key it asks for.
                    int origin = originNodes.get(rand.nextInt(originNodes.size()));

                    request req = new request(id, priority, origin, stats.now());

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
        simulationThread.start();
        SystemMonitor.logEvent("SYSTEM", "Simulation started at " + requestsPerSecond + " req/sec");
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

    public boolean isPaused() {
        return paused;
    }

    public int getRequestsPerSecond() {
        return requestsPerSecond;
    }

    public void setRequestsPerSecond(int requestsPerSecond) {
        this.requestsPerSecond = Math.max(MIN_RATE, Math.min(MAX_RATE, requestsPerSecond));
        SystemMonitor.logEvent("SYSTEM", "Simulation rate adjusted to " + this.requestsPerSecond + " req/sec");
    }
}
