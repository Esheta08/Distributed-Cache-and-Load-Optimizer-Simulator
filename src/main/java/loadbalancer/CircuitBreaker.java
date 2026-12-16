package loadbalancer;

import java.util.function.LongSupplier;

/**
 * Per-server circuit breaker: how the load balancer learns a server is down without being told.
 *
 * <ul>
 *   <li><b>CLOSED</b>: requests flow. {@code failureThreshold} failures in a row open it.</li>
 *   <li><b>OPEN</b>: the server gets no requests. After {@code openMillis} the next request
 *       is let through as a trial.</li>
 *   <li><b>HALF_OPEN</b>: one trial request is in flight. Success closes the breaker, failure
 *       opens it again for another {@code openMillis}.</li>
 * </ul>
 *
 * Health checks are direct evidence and override the timer: a failed check opens the breaker
 * (or restarts its open period, so no request is spent on a trial while checks keep failing),
 * and a passing check closes it at once. Trials only matter when health checks are off or
 * further apart than the open period. Thread-safe.
 */
public final class CircuitBreaker {

    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final int failureThreshold;
    private final long openNanos;
    private final LongSupplier nanoClock;

    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long openedAt;

    public CircuitBreaker(int failureThreshold, long openMillis, LongSupplier nanoClock) {
        if (failureThreshold < 1) {
            throw new IllegalArgumentException("failureThreshold must be at least 1");
        }
        this.failureThreshold = failureThreshold;
        this.openNanos = openMillis * 1_000_000L;
        this.nanoClock = nanoClock;
    }

    /**
     * Whether a request may go to this server now. When an open breaker's wait is over, the
     * first caller gets {@code true} and becomes the half-open trial; others get {@code false}
     * until the trial reports back.
     */
    public synchronized boolean allowRequest() {
        return switch (state) {
            case CLOSED -> true;
            case HALF_OPEN -> false;
            case OPEN -> {
                if (openPeriodOver()) {
                    state = State.HALF_OPEN;
                    yield true;
                }
                yield false;
            }
        };
    }

    /** Whether the server would be offered a request right now, without claiming a trial. */
    public synchronized boolean isAvailable() {
        return state == State.CLOSED || (state == State.OPEN && openPeriodOver());
    }

    /** @return true if this closed a breaker that was open or half-open */
    public synchronized boolean recordSuccess() {
        consecutiveFailures = 0;
        boolean wasOpen = state != State.CLOSED;
        state = State.CLOSED;
        return wasOpen;
    }

    /** @return true if this opened the breaker */
    public synchronized boolean recordFailure() {
        consecutiveFailures++;
        if (state == State.HALF_OPEN || (state == State.CLOSED && consecutiveFailures >= failureThreshold)) {
            open();
            return true;
        }
        return false;
    }

    /** Health check failed: open now, or restart the open period. @return true if it was not already open */
    public synchronized boolean healthCheckFailed() {
        boolean wasOpen = state == State.OPEN;
        open();
        return !wasOpen;
    }

    /** Health check passed: the server answers, so close. @return true if this closed it */
    public synchronized boolean healthCheckPassed() {
        return recordSuccess();
    }

    /** Operator brought the server back by hand: trust it immediately. */
    public synchronized void reset() {
        state = State.CLOSED;
        consecutiveFailures = 0;
    }

    public synchronized State state() {
        return state;
    }

    private void open() {
        state = State.OPEN;
        openedAt = nanoClock.getAsLong();
        consecutiveFailures = 0;
    }

    private boolean openPeriodOver() {
        return nanoClock.getAsLong() - openedAt >= openNanos;
    }
}
