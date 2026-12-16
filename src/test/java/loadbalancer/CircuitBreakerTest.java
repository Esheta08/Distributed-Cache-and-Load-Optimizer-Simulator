package loadbalancer;

import loadbalancer.CircuitBreaker.State;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CircuitBreakerTest {

    private static final long MS = 1_000_000L;

    private final AtomicLong clock = new AtomicLong();
    private final CircuitBreaker breaker = new CircuitBreaker(3, 100, clock::get);

    @Test
    void opensAfterThresholdFailuresInARow() {
        assertFalse(breaker.recordFailure());
        assertFalse(breaker.recordFailure());
        assertTrue(breaker.recordFailure());
        assertEquals(State.OPEN, breaker.state());
        assertFalse(breaker.allowRequest());
    }

    @Test
    void aSuccessResetsTheFailureCount() {
        breaker.recordFailure();
        breaker.recordFailure();
        breaker.recordSuccess();
        breaker.recordFailure();
        breaker.recordFailure();
        assertEquals(State.CLOSED, breaker.state());
    }

    @Test
    void afterTheOpenPeriodExactlyOneTrialIsAllowed() {
        open();
        clock.addAndGet(99 * MS);
        assertFalse(breaker.isAvailable());
        assertFalse(breaker.allowRequest());

        clock.addAndGet(MS);
        assertTrue(breaker.isAvailable());
        assertTrue(breaker.allowRequest(), "first caller gets the trial");
        assertEquals(State.HALF_OPEN, breaker.state());
        assertFalse(breaker.allowRequest(), "others wait for the trial");
        assertFalse(breaker.isAvailable());
    }

    @Test
    void trialSuccessClosesAndTrialFailureReopens() {
        open();
        clock.addAndGet(100 * MS);
        breaker.allowRequest();
        assertTrue(breaker.recordSuccess());
        assertEquals(State.CLOSED, breaker.state());

        open();
        clock.addAndGet(100 * MS);
        breaker.allowRequest();
        assertTrue(breaker.recordFailure(), "one failed trial is enough");
        assertEquals(State.OPEN, breaker.state());
        assertFalse(breaker.allowRequest(), "a fresh open period started");
    }

    @Test
    void failedHealthCheckOpensImmediately() {
        assertTrue(breaker.healthCheckFailed());
        assertEquals(State.OPEN, breaker.state());
        assertFalse(breaker.healthCheckFailed(), "already open");
    }

    @Test
    void failedHealthChecksKeepRestartingTheOpenPeriodSoNoTrialIsWasted() {
        breaker.healthCheckFailed();
        clock.addAndGet(80 * MS);
        breaker.healthCheckFailed();
        clock.addAndGet(80 * MS);       // 160 ms since opening, 80 ms since the last failed check
        assertFalse(breaker.allowRequest());
    }

    @Test
    void passingHealthCheckClosesAtOnce() {
        breaker.healthCheckFailed();
        assertTrue(breaker.healthCheckPassed());
        assertEquals(State.CLOSED, breaker.state());
        assertFalse(breaker.healthCheckPassed(), "already closed");
    }

    @Test
    void resetClosesAtOnce() {
        open();
        breaker.reset();
        assertEquals(State.CLOSED, breaker.state());
        assertTrue(breaker.allowRequest());
    }

    private void open() {
        breaker.healthCheckFailed();
    }
}
