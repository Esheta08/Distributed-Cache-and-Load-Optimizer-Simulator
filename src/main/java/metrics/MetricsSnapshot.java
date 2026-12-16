package metrics;

/**
 * Immutable, internally consistent view of {@link Metrics} at one moment.
 *
 * Counters are all-time totals. Latency figures cover the most recent completed requests
 * (see {@link Metrics#LATENCY_WINDOW}); throughput covers the last few seconds
 * (see {@link Metrics#THROUGHPUT_WINDOW_MILLIS}).
 */
public class MetricsSnapshot {

    private final int completedRequests;
    private final int cacheHits;
    private final int cacheMisses;
    private final int rejectedRequests;
    private final int droppedRequests;
    private final int retries;
    private final int failedAttempts;

    private final int latencySampleCount;
    private final double averageLatencyMillis;
    private final double p50LatencyMillis;
    private final double p95LatencyMillis;
    private final double p99LatencyMillis;
    private final double averageQueueWaitMillis;
    private final double averageNetworkMillis;
    private final double averageProcessingMillis;

    private final double throughputPerSecond;

    MetricsSnapshot(
            int completedRequests,
            int cacheHits,
            int cacheMisses,
            int rejectedRequests,
            int droppedRequests,
            int retries,
            int failedAttempts,
            int latencySampleCount,
            double averageLatencyMillis,
            double p50LatencyMillis,
            double p95LatencyMillis,
            double p99LatencyMillis,
            double averageQueueWaitMillis,
            double averageNetworkMillis,
            double averageProcessingMillis,
            double throughputPerSecond) {
        this.completedRequests = completedRequests;
        this.cacheHits = cacheHits;
        this.cacheMisses = cacheMisses;
        this.rejectedRequests = rejectedRequests;
        this.droppedRequests = droppedRequests;
        this.retries = retries;
        this.failedAttempts = failedAttempts;
        this.latencySampleCount = latencySampleCount;
        this.averageLatencyMillis = averageLatencyMillis;
        this.p50LatencyMillis = p50LatencyMillis;
        this.p95LatencyMillis = p95LatencyMillis;
        this.p99LatencyMillis = p99LatencyMillis;
        this.averageQueueWaitMillis = averageQueueWaitMillis;
        this.averageNetworkMillis = averageNetworkMillis;
        this.averageProcessingMillis = averageProcessingMillis;
        this.throughputPerSecond = throughputPerSecond;
    }

    /** Requests that were routed to a server and finished processing. */
    public int getCompletedRequests() {
        return completedRequests;
    }

    public int getCacheHits() {
        return cacheHits;
    }

    public int getCacheMisses() {
        return cacheMisses;
    }

    /** Cache hits as a percentage of completed requests. */
    public double getHitRatio() {
        int lookups = cacheHits + cacheMisses;
        return lookups == 0 ? 0 : (cacheHits * 100.0) / lookups;
    }

    /** Requests turned away at the door because the queue was full. */
    public int getRejectedRequests() {
        return rejectedRequests;
    }

    /** Requests accepted into the queue but never completed (retries exhausted, or no room to retry). */
    public int getDroppedRequests() {
        return droppedRequests;
    }

    /** Times a request was sent back to the queue because no server was available. */
    public int getRetries() {
        return retries;
    }

    /** Requests sent to a server that was down (each cost a wasted network hop and was re-routed). */
    public int getFailedAttempts() {
        return failedAttempts;
    }

    /** How many recent requests the latency figures are computed from. */
    public int getLatencySampleCount() {
        return latencySampleCount;
    }

    /** Mean end-to-end latency: creation to completion. */
    public double getAverageLatencyMillis() {
        return averageLatencyMillis;
    }

    public double getP50LatencyMillis() {
        return p50LatencyMillis;
    }

    public double getP95LatencyMillis() {
        return p95LatencyMillis;
    }

    public double getP99LatencyMillis() {
        return p99LatencyMillis;
    }

    /** Mean time from creation until the network hop starts: queueing, retry back-off and server selection. */
    public double getAverageQueueWaitMillis() {
        return averageQueueWaitMillis;
    }

    /** Mean simulated network time to reach the chosen server. */
    public double getAverageNetworkMillis() {
        return averageNetworkMillis;
    }

    /** Mean time the server spent on the request (cache lookup, plus work on a miss). */
    public double getAverageProcessingMillis() {
        return averageProcessingMillis;
    }

    /** Completed requests per second over the recent throughput window. */
    public double getThroughputPerSecond() {
        return throughputPerSecond;
    }
}
