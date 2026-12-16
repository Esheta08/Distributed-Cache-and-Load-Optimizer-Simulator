
package app;

import config.SimulationConfig;
import loadbalancer.LoadBalancer;
import metrics.Metrics;
import routing.Graph;
import simulation.SimulationController;
import model.Request;
import model.Server;
import monitoring.DashboardSnapshot;
import monitoring.SystemMonitor;
import queue.RequestQueue;
import ui.Dashboard;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts the simulator. Usage: {@code java -jar <jar> [settings.properties]}. The optional file
 * overrides any of the bundled defaults (see simulator.properties).
 */
public class Main {

    public static void main(String[] args) {

        SimulationConfig config;
        try {
            config = args.length > 0 ? SimulationConfig.load(Path.of(args[0])) : SimulationConfig.defaults();
        } catch (NoSuchFileException e) {
            System.err.println("Settings file not found: " + args[0]);
            System.exit(2);
            return;
        } catch (IOException e) {
            System.err.println("Cannot read settings file " + args[0] + ": " + e.getMessage());
            System.exit(2);
            return;
        } catch (IllegalArgumentException e) {
            System.err.println("Invalid settings: " + e.getMessage());
            System.exit(2);
            return;
        }

        System.out.println("===== Distributed Cache & Intelligent Load Optimizer =====\n");
        SystemMonitor.logEvent("SYSTEM", "Distributed Cache Load Optimizer boot sequence started");

        Graph network = new Graph();
        for (int node : config.nodes()) {
            network.addNode(node);
        }
        for (SimulationConfig.Link link : config.links()) {
            network.addConnection(link.from(), link.to(), link.latencyMillis());
        }

        network.displayGraph();

        Metrics stats = new Metrics();
        RequestQueue requestQueue = new RequestQueue(config.queueCapacity());
        LoadBalancer lb = new LoadBalancer(network, requestQueue, stats,
                config.loadWeight(), config.failureProbability(), config.recoveryMillis());
        List<Integer> serverNodes = config.serverNodes();
        List<Integer> clientNodes = config.clientNodes();
        SimulationController simulation = new SimulationController(requestQueue, stats, clientNodes,
                config.keyCount(), config.initialRatePerSecond());

        for (int nodeId : serverNodes) {
            lb.addServer(new Server(nodeId, config.cacheCapacity()));
        }

        System.out.println("\nServers on nodes " + serverNodes + "; clients enter at nodes " + clientNodes + "\n");
        SystemMonitor.logEvent("SYSTEM", serverNodes.size() + " servers registered on nodes " + serverNodes
                + "; " + clientNodes.size() + " client entry nodes");

        // Set on the Swing thread, read by the refresh thread: AtomicReference makes the write visible.
        AtomicReference<Dashboard> dashboard = new AtomicReference<>();
        SwingUtilities.invokeLater(() -> dashboard.set(new Dashboard(network, simulation)));

        simulation.startSimulation();

        ExecutorService executor = Executors.newFixedThreadPool(config.workerThreads());

        for (int i = 0; i < config.workerThreads(); i++) {
            executor.submit(() -> {

                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        // Blocks until work arrives: no polling, no artificial delay.
                        Request req = requestQueue.takeNextRequest();
                        lb.handleRequest(req);
                        System.out.println("---------------");

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            executor.shutdownNow();
            lb.shutdown();
        }, "worker-shutdown"));

        Thread metricsThread = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(3000);
                    stats.printStats();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }, "metrics-printer");
        metricsThread.setDaemon(true);
        metricsThread.start();

        Thread dashboardThread = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(1000);

                    Dashboard current = dashboard.get();
                    if (current != null) {
                        current.update(new DashboardSnapshot(
                                requestQueue.size(),
                                requestQueue.capacity(),
                                stats.snapshot(),
                                simulation.isPaused(),
                                simulation.getRequestsPerSecond(),
                                lb.getServerSnapshots(),
                                SystemMonitor.getRecentEvents(),
                                System.currentTimeMillis()
                        ));
                    }

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }, "dashboard-refresh");
        dashboardThread.setDaemon(true);
        dashboardThread.start();
    }
}