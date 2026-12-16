
package app;

import config.SimulationConfig;
import loadbalancer.LoadBalancer;
import metrics.Metrics;
import routing.Graph;
import simulation.SimulationController;
import simulation.SimulationEngine;
import monitoring.DashboardSnapshot;
import monitoring.SystemMonitor;
import queue.RequestQueue;
import ui.Dashboard;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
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

        SimulationEngine engine = new SimulationEngine(config);
        Graph network = engine.network();
        Metrics stats = engine.metrics();
        RequestQueue requestQueue = engine.queue();
        LoadBalancer lb = engine.balancer();
        SimulationController simulation = engine.generator();

        network.displayGraph();

        List<Integer> serverNodes = config.serverNodes();
        List<Integer> clientNodes = config.clientNodes();
        System.out.println("\nServers on nodes " + serverNodes + "; clients enter at nodes " + clientNodes);
        System.out.println("Cache: " + config.cachePolicy().id() + ", " + config.cacheCapacity()
                + " entries per server | Strategy: " + config.strategy().id()
                + " | Keys: " + config.keyCount() + ", Zipf exponent " + config.zipfExponent() + "\n");
        SystemMonitor.logEvent("SYSTEM", serverNodes.size() + " servers registered on nodes " + serverNodes
                + "; " + clientNodes.size() + " client entry nodes");
        SystemMonitor.logEvent("SYSTEM", "Cache policy " + config.cachePolicy().id()
                + ", balancing strategy " + config.strategy().id());

        // Set on the Swing thread, read by the refresh thread: AtomicReference makes the write visible.
        AtomicReference<Dashboard> dashboard = new AtomicReference<>();
        SwingUtilities.invokeLater(() -> dashboard.set(new Dashboard(network, simulation)));

        engine.start();
        Runtime.getRuntime().addShutdownHook(new Thread(engine::stop, "engine-shutdown"));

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