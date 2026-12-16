package loadbalancer;

import metrics.Metrics;
import metrics.MetricsSnapshot;
import model.Request;
import model.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import queue.RequestQueue;
import routing.Graph;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadBalancerTest {

    private static final int CACHE = 2;
    private static final int LOAD_WEIGHT = 5;
    private static final double NO_FAILURES = 0.0;

    private final List<LoadBalancer> created = new ArrayList<>();

    @AfterEach
    void stopSchedulers() {
        created.forEach(LoadBalancer::shutdown);
    }

    private LoadBalancer balancer(Graph graph, RequestQueue queue, Metrics metrics, long recoveryMillis) {
        LoadBalancer lb = new LoadBalancer(graph, queue, metrics, LOAD_WEIGHT, NO_FAILURES, recoveryMillis);
        created.add(lb);
        return lb;
    }

    /** 0 --a-- 1 --b-- 2 */
    private static Graph line(int a, int b) {
        Graph graph = new Graph();
        for (int i = 0; i < 3; i++) {
            graph.addNode(i);
        }
        graph.addConnection(0, 1, a);
        graph.addConnection(1, 2, b);
        return graph;
    }

    @Test
    void neverPicksAnUnreachableServerEvenUnderLoad() {
        Graph graph = new Graph();
        graph.addNode(0);
        graph.addNode(1);
        graph.addNode(2);
        graph.addConnection(0, 2, 5);                     // node 1 is isolated
        LoadBalancer lb = balancer(graph, new RequestQueue(10), new Metrics(), 5000);
        Server isolated = new Server(1, CACHE);
        Server reachable = new Server(2, CACHE);
        lb.addServer(isolated);
        lb.addServer(reachable);
        for (int i = 0; i < 5; i++) {
            isolated.increaseLoad();                     // MAX_VALUE + load used to overflow negative
        }

        lb.handleRequest(new Request(3, 1, 0));

        assertEquals(0, isolated.getProcessedRequests());
        assertEquals(1, reachable.getProcessedRequests());
    }

    @Test
    void routesFromTheRequestsOriginNode() {
        LoadBalancer lb = balancer(line(5, 5), new RequestQueue(10), new Metrics(), 5000);
        Server atZero = new Server(0, CACHE);
        Server atTwo = new Server(2, CACHE);
        lb.addServer(atZero);
        lb.addServer(atTwo);

        lb.handleRequest(new Request(3, 1, 2));          // enters at node 2, which hosts a server

        assertEquals(1, atTwo.getProcessedRequests());
        assertEquals(0, atZero.getProcessedRequests());
    }

    @Test
    void loadCanOutweighDistance() {
        // From node 1: server 0 is 1 ms away, server 2 is 3 ms away.
        LoadBalancer lb = balancer(line(1, 3), new RequestQueue(10), new Metrics(), 5000);
        Server near = new Server(0, CACHE);
        Server far = new Server(2, CACHE);
        lb.addServer(near);
        lb.addServer(far);

        lb.handleRequest(new Request(1, 1, 1));
        assertEquals(1, near.getProcessedRequests(), "idle: nearer server wins (1 < 3)");

        near.increaseLoad();                             // near scores 1 + 5 = 6 > 3
        lb.handleRequest(new Request(2, 1, 1));
        assertEquals(1, far.getProcessedRequests(), "loaded: farther idle server wins");
    }

    @Test
    void routesWithTheGivenStrategy() {
        LoadBalancer lb = new LoadBalancer(line(1, 50), new RequestQueue(10), new Metrics(),
                Strategy.ROUND_ROBIN.create(LOAD_WEIGHT), NO_FAILURES, 5000, new java.util.Random(1));
        created.add(lb);
        Server near = new Server(0, CACHE);
        Server far = new Server(2, CACHE);
        lb.addServer(near);
        lb.addServer(far);

        lb.handleRequest(new Request(1, 1, 1));
        lb.handleRequest(new Request(2, 1, 1));

        assertEquals(1, near.getProcessedRequests());
        assertEquals(1, far.getProcessedRequests(), "round-robin ignores the 50 ms distance");
    }

    @Test
    void measuresQueueNetworkAndProcessingTime() throws InterruptedException {
        Graph graph = new Graph();
        graph.addNode(0);
        graph.addNode(1);
        graph.addConnection(0, 1, 8);
        Metrics metrics = new Metrics();
        LoadBalancer lb = balancer(graph, new RequestQueue(10), metrics, 5000);
        lb.addServer(new Server(1, CACHE));

        Request request = new Request(2, 1, 0, metrics.now());
        Thread.sleep(30);                                // waits "in the queue"
        lb.handleRequest(request);

        MetricsSnapshot s = metrics.snapshot();
        assertEquals(1, s.getCompletedRequests());
        assertTrue(s.getAverageQueueWaitMillis() >= 30, "queue wait " + s.getAverageQueueWaitMillis());
        assertTrue(s.getAverageNetworkMillis() >= 8, "network " + s.getAverageNetworkMillis());
        assertTrue(s.getAverageProcessingMillis() >= 100, "miss processing " + s.getAverageProcessingMillis());
        assertEquals(s.getAverageLatencyMillis(),
                s.getAverageQueueWaitMillis() + s.getAverageNetworkMillis() + s.getAverageProcessingMillis(),
                1e-6);
    }

    @Test
    void retriesWhenNoServerIsUpThenDrops() {
        RequestQueue queue = new RequestQueue(10);
        Metrics metrics = new Metrics();
        LoadBalancer lb = balancer(line(1, 1), queue, metrics, 60_000);
        Server only = new Server(2, CACHE);
        lb.addServer(only);
        lb.failServer(only);

        lb.handleRequest(new Request(1, 1, 0));
        for (int attempt = 0; attempt < 3; attempt++) {
            Request retried = queue.getNextRequest();
            assertNotNull(retried, "request should be back in the queue");
            lb.handleRequest(retried);
        }

        assertTrue(queue.isEmpty());
        MetricsSnapshot s = metrics.snapshot();
        assertEquals(3, s.getRetries());
        assertEquals(1, s.getDroppedRequests());
        assertEquals(0, s.getCompletedRequests());
    }

    @Test
    void failedServerRecoversAfterExactlyTheRecoveryTime() throws InterruptedException {
        LoadBalancer lb = balancer(line(1, 1), new RequestQueue(10), new Metrics(), 300);
        Server server = new Server(2, CACHE);
        lb.addServer(server);

        long start = System.nanoTime();
        lb.failServer(server);
        assertFalse(server.isActive());

        Thread.sleep(150);
        lb.failServer(server);                           // already down: must not schedule again
        Thread.sleep(100);                               // t = 250 ms
        assertFalse(server.isActive(), "still down before the recovery time");

        long deadline = start + TimeUnit.SECONDS.toNanos(2);
        while (!server.isActive() && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        long upAfterMillis = (System.nanoTime() - start) / 1_000_000;
        assertTrue(server.isActive());
        assertTrue(upAfterMillis >= 300 && upAfterMillis < 600, "recovered after " + upAfterMillis + " ms");
    }

    @Test
    void secondOutageLastsTheFullRecoveryTime() throws InterruptedException {
        LoadBalancer lb = balancer(line(1, 1), new RequestQueue(10), new Metrics(), 300);
        Server server = new Server(2, CACHE);
        lb.addServer(server);

        lb.failServer(server);
        waitUntilActive(server);
        lb.failServer(server);
        Thread.sleep(200);
        assertFalse(server.isActive(), "an old schedule must not end the new outage early");
        waitUntilActive(server);
        assertTrue(server.isActive());
    }

    private static void waitUntilActive(Server server) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!server.isActive() && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
    }
}
