
package App;

import LoadBalancer.loadbalancer;
import Metrics.metrics;
import Routing.graph;
import Simulation.SimulationController;
import model.request;
import model.server;
import monitoring.DashboardSnapshot;
import monitoring.SystemMonitor;
import queue.RequestQueue;
import ui.DashBoard;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

public class Main {

    /**
     * Network nodes that host a server. Every other node is a client entry point, so each
     * request crosses the network. Chosen so each client is at most 2 ms from its nearest
     * server and has a second server a few ms further out.
     */
    private static final List<Integer> SERVER_NODES = List.of(2, 4, 5, 7);

    public static void main(String[] args) {

        System.out.println("===== Distributed Cache & Intelligent Load Optimizer =====\n");
        SystemMonitor.logEvent("SYSTEM", "Distributed Cache Load Optimizer boot sequence started");

        graph network = new graph();

        for (int i = 0; i < 10; i++) {
            network.addServer(i);
        }

        network.addConnection(0, 1, 4);
        network.addConnection(0, 2, 2);
        network.addConnection(1, 2, 1);
        network.addConnection(1, 3, 5);
        network.addConnection(2, 3, 8);

        network.addConnection(2, 4, 3);
        network.addConnection(3, 5, 2);
        network.addConnection(4, 5, 4);
        network.addConnection(4, 6, 6);
        network.addConnection(5, 7, 3);

        network.addConnection(6, 7, 1);
        network.addConnection(6, 8, 7);
        network.addConnection(7, 8, 2);
        network.addConnection(8, 9, 3);

        network.addConnection(0, 9, 10);
        network.addConnection(1, 7, 6);
        network.addConnection(2, 8, 5);
        network.addConnection(3, 9, 4);
        network.addConnection(5, 9, 2);

        network.displayGraph();
    
        metrics stats = new metrics();
        RequestQueue requestQueue = new RequestQueue();
        loadbalancer lb = new loadbalancer(network, requestQueue, stats);
        List<Integer> clientNodes = new ArrayList<>(network.getServers());
        clientNodes.removeAll(SERVER_NODES);
        SimulationController simulation = new SimulationController(requestQueue, stats, clientNodes);

        for (int nodeId : SERVER_NODES) {
            lb.addServer(new server(nodeId));
        }

        System.out.println("\nServers on nodes " + SERVER_NODES + "; clients enter at nodes " + clientNodes + "\n");
        SystemMonitor.logEvent("SYSTEM", SERVER_NODES.size() + " servers registered on nodes " + SERVER_NODES
                + "; " + clientNodes.size() + " client entry nodes");

        // Set on the Swing thread, read by the refresh thread: AtomicReference makes the write visible.
        AtomicReference<DashBoard> dashboard = new AtomicReference<>();
        SwingUtilities.invokeLater(() -> dashboard.set(new DashBoard(network, simulation)));

        simulation.startSimulation();

        ExecutorService executor = Executors.newFixedThreadPool(6);

        for (int i = 0; i < 6; i++) {
            executor.submit(() -> {

                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        // Blocks until work arrives: no polling, no artificial delay.
                        request req = requestQueue.takeNextRequest();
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

                    DashBoard current = dashboard.get();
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