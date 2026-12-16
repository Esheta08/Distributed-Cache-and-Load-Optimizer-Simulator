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
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the balancer finds out about dead servers, and operator kill/recover. */
class FailureDetectionTest {

    private static final HealthSettings NO_PINGS = new HealthSettings(0, 3, 200);

    private final List<LoadBalancer> created = new ArrayList<>();
    private final Metrics metrics = new Metrics();
    private Server near;
    private Server far;

    @AfterEach
    void stop() {
        created.forEach(LoadBalancer::shutdown);
    }

    /** Node 1 is the client; server 0 is 1 ms away, server 2 is 3 ms away. */
    private LoadBalancer balancer(HealthSettings health, long recoveryMillis) {
        Graph graph = new Graph();
        for (int i = 0; i < 3; i++) {
            graph.addNode(i);
        }
        graph.addConnection(0, 1, 1);
        graph.addConnection(1, 2, 3);
        LoadBalancer lb = new LoadBalancer(graph, new RequestQueue(10), metrics,
                Strategy.LATENCY_AWARE.create(5), 0.0, recoveryMillis, new Random(1), health);
        created.add(lb);
        near = new Server(0, 2);
        far = new Server(2, 2);
        lb.addServer(near);
        lb.addServer(far);
        return lb;
    }

    @Test
    void aRequestToAnUndetectedDeadServerIsReroutedAndCounted() {
        LoadBalancer lb = balancer(NO_PINGS, 60_000);
        lb.failServer(near, false);

        lb.handleRequest(new Request(1, 1, 1));

        MetricsSnapshot s = metrics.snapshot();
        assertEquals(1, s.getFailedAttempts(), "the balancer still trusted the near server");
        assertEquals(1, s.getCompletedRequests(), "and then re-routed the request");
        assertEquals(1, far.getProcessedRequests());
        assertEquals(0, s.getRetries(), "re-routing is immediate, not a queue retry");
    }

    @Test
    void enoughFailuresOpenTheBreakerAndStopTheWaste() {
        LoadBalancer lb = balancer(new HealthSettings(0, 3, 60_000), 60_000);   // stays open all test
        lb.failServer(near, false);

        for (int i = 0; i < 10; i++) {
            lb.handleRequest(new Request(i, 1, 1));
        }

        assertEquals(3, metrics.snapshot().getFailedAttempts(), "threshold is 3, then the circuit is open");
        assertEquals(CircuitBreaker.State.OPEN, lb.breakerState(near));
        assertEquals(10, far.getProcessedRequests());
    }

    @Test
    void anOpenBreakerRetriesTheDeadServerOncePerOpenPeriod() throws InterruptedException {
        LoadBalancer lb = balancer(NO_PINGS, 60_000);   // 200 ms open period
        lb.failServer(near, false);
        for (int i = 0; i < 3; i++) {
            lb.handleRequest(new Request(i, 1, 1));
        }
        assertEquals(3, metrics.snapshot().getFailedAttempts());

        Thread.sleep(220);
        lb.handleRequest(new Request(10, 1, 1));       // the trial: fails, breaker reopens
        lb.handleRequest(new Request(11, 1, 1));       // inside the new open period: no attempt

        assertEquals(4, metrics.snapshot().getFailedAttempts());
        assertEquals(CircuitBreaker.State.OPEN, lb.breakerState(near));
        assertEquals(5, far.getProcessedRequests(), "every request still completed");
    }

    @Test
    void aFailedHealthCheckTakesTheServerOutBeforeAnyRequestFails() {
        LoadBalancer lb = balancer(NO_PINGS, 60_000);
        lb.failServer(near, false);
        lb.runHealthChecks();

        lb.handleRequest(new Request(1, 1, 1));

        assertEquals(0, metrics.snapshot().getFailedAttempts());
        assertEquals(CircuitBreaker.State.OPEN, lb.breakerState(near));
    }

    @Test
    void aPassingHealthCheckPutsARecoveredServerBackAtOnce() {
        LoadBalancer lb = balancer(NO_PINGS, 60_000);
        lb.failServer(near, false);
        lb.runHealthChecks();
        near.recover();                         // back up, but the balancer doesn't know yet
        assertEquals(CircuitBreaker.State.OPEN, lb.breakerState(near));

        lb.runHealthChecks();
        assertEquals(CircuitBreaker.State.CLOSED, lb.breakerState(near));
        lb.handleRequest(new Request(1, 1, 1));
        assertEquals(1, near.getProcessedRequests());
    }

    @Test
    void withoutHealthChecksATrialRequestBringsARecoveredServerBack() throws InterruptedException {
        LoadBalancer lb = balancer(NO_PINGS, 60_000);
        lb.failServer(near, false);
        for (int i = 0; i < 3; i++) {
            lb.handleRequest(new Request(i, 1, 1));   // opens the breaker
        }
        near.recover();
        lb.handleRequest(new Request(5, 1, 1));
        assertEquals(0, near.getProcessedRequests(), "still inside the open period");

        Thread.sleep(220);
        lb.handleRequest(new Request(6, 1, 1));       // the trial goes to the near server
        assertEquals(1, near.getProcessedRequests());
        assertEquals(CircuitBreaker.State.CLOSED, lb.breakerState(near));
    }

    @Test
    void periodicHealthChecksRunOnTheirOwn() throws InterruptedException {
        LoadBalancer lb = balancer(new HealthSettings(50, 3, 200), 60_000);
        lb.failServer(near, false);

        long deadline = System.nanoTime() + 2_000_000_000L;
        while (lb.breakerState(near) != CircuitBreaker.State.OPEN && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(CircuitBreaker.State.OPEN, lb.breakerState(near));
    }

    @Test
    void aKilledServerStaysDownUntilRecoveredByHand() throws InterruptedException {
        LoadBalancer lb = balancer(NO_PINGS, 100);
        assertTrue(lb.failServer(near, false));
        Thread.sleep(250);
        assertFalse(near.isActive(), "no automatic recovery");

        assertTrue(lb.recoverServer(near));
        assertTrue(near.isActive());
        assertEquals(CircuitBreaker.State.CLOSED, lb.breakerState(near), "operator vouches for it");
        assertFalse(lb.recoverServer(near), "already up");
    }

    @Test
    void recoveringByHandCancelsTheScheduledRecovery() throws InterruptedException {
        LoadBalancer lb = balancer(NO_PINGS, 200);
        lb.failServer(near, true);              // would come back at t = 200 ms
        lb.recoverServer(near);
        lb.failServer(near, false);             // a new outage the operator keeps down

        Thread.sleep(350);
        assertFalse(near.isActive(), "the old schedule must not end the new outage");
    }

    @Test
    void switchingStrategyTakesEffectForTheNextRequest() {
        LoadBalancer lb = balancer(NO_PINGS, 60_000);
        lb.handleRequest(new Request(1, 1, 1));
        assertEquals(1, near.getProcessedRequests());

        lb.setStrategy(Strategy.ROUND_ROBIN.create(5));
        lb.handleRequest(new Request(2, 1, 1));
        lb.handleRequest(new Request(3, 1, 1));
        assertEquals(1, far.getProcessedRequests(), "round-robin sends one of two to the far server");
    }
}
