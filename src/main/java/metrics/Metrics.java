package metrics;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * Thread-safe metrics for one simulation run. Create one instance per run and pass it to the
 * components that report into it; a fresh instance is a reset.
 */
public class Metrics {

    /** By default, latency statistics cover this many most recent completed requests. */
    public static final int LATENCY_WINDOW = 1000;

    /** Throughput is completions per second over this trailing window. */
    public static final long THROUGHPUT_WINDOW_MILLIS = 5000;

    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final LongSupplier nanoClock;
    private long startNanos;

    private int completedRequests;
    private int cacheHits;
    private int cacheMisses;
    private int rejectedRequests;
    private int droppedRequests;
    private int retries;
    private int failedAttempts;

    // Ring buffers of the most recent latencyWindow completions, all in nanoseconds.
    private final int latencyWindow;
    private final long[] totalLatency;
    private final long[] queueWait;
    private final long[] network;
    private final long[] processing;
    private int nextSlot;
    private int sampleCount;

    private final Deque<Long> completionTimes = new ArrayDeque<>();

    public Metrics() {
        this(System::nanoTime);
    }

    /** @param nanoClock time source in nanoseconds; injectable so tests can control time. */
    public Metrics(LongSupplier nanoClock) {
        this(nanoClock, LATENCY_WINDOW);
    }

    /** @param latencyWindow how many most recent completions latency statistics cover */
    public Metrics(LongSupplier nanoClock, int latencyWindow) {
        if (latencyWindow < 1) {
            throw new IllegalArgumentException("latencyWindow must be at least 1");
        }
        this.nanoClock = nanoClock;
        this.startNanos = nanoClock.getAsLong();
        this.latencyWindow = latencyWindow;
        this.totalLatency = new long[latencyWindow];
        this.queueWait = new long[latencyWindow];
        this.network = new long[latencyWindow];
        this.processing = new long[latencyWindow];
    }

    /** Current time on this instance's clock, in nanoseconds. */
    public long now() {
        return nanoClock.getAsLong();
    }

    /**
     * Records one completed request. All durations are in nanoseconds and should add up to the
     * request's end-to-end time.
     */
    public synchronized void recordCompletion(
            boolean cacheHit, long queueWaitNanos, long networkNanos, long processingNanos) {

        completedRequests++;
        if (cacheHit) {
            cacheHits++;
        } else {
            cacheMisses++;
        }

        totalLatency[nextSlot] = queueWaitNanos + networkNanos + processingNanos;
        queueWait[nextSlot] = queueWaitNanos;
        network[nextSlot] = networkNanos;
        processing[nextSlot] = processingNanos;
        nextSlot = (nextSlot + 1) % latencyWindow;
        sampleCount = Math.min(sampleCount + 1, latencyWindow);

        long completedAt = now();
        completionTimes.addLast(completedAt);
        pruneCompletions(completedAt);
    }

    public synchronized void recordRejected() {
        rejectedRequests++;
    }

    public synchronized void recordDropped() {
        droppedRequests++;
    }

    public synchronized void recordRetry() {
        retries++;
    }

    /** A request reached a server that turned out to be down and had to be re-routed. */
    public synchronized void recordFailedAttempt() {
        failedAttempts++;
    }

    /** Clears every count and sample, as if this instance had just been created. */
    public synchronized void reset() {
        startNanos = now();
        completedRequests = 0;
        cacheHits = 0;
        cacheMisses = 0;
        rejectedRequests = 0;
        droppedRequests = 0;
        retries = 0;
        failedAttempts = 0;
        nextSlot = 0;
        sampleCount = 0;
        completionTimes.clear();
    }

    public synchronized MetricsSnapshot snapshot() {
        long nowNanos = now();
        pruneCompletions(nowNanos);

        long[] sorted = Arrays.copyOf(totalLatency, sampleCount);
        Arrays.sort(sorted);

        // Early in a run the window hasn't filled yet; divide by the time actually elapsed.
        long windowNanos = Math.min(THROUGHPUT_WINDOW_MILLIS * NANOS_PER_MILLI, nowNanos - startNanos);
        double throughput = windowNanos <= 0 ? 0 : completionTimes.size() / (windowNanos / 1e9);

        return new MetricsSnapshot(
                completedRequests,
                cacheHits,
                cacheMisses,
                rejectedRequests,
                droppedRequests,
                retries,
                failedAttempts,
                sampleCount,
                toMillis(mean(totalLatency)),
                toMillis(percentile(sorted, 50)),
                toMillis(percentile(sorted, 95)),
                toMillis(percentile(sorted, 99)),
                toMillis(mean(queueWait)),
                toMillis(mean(network)),
                toMillis(mean(processing)),
                throughput);
    }

    public void printStats() {
        MetricsSnapshot s = snapshot();

        System.out.println("\n ===== SYSTEM METRICS =====");
        System.out.println("Completed: " + s.getCompletedRequests()
                + " | Rejected (queue full): " + s.getRejectedRequests()
                + " | Dropped: " + s.getDroppedRequests()
                + " | Retries: " + s.getRetries()
                + " | Failed attempts: " + s.getFailedAttempts());
        System.out.printf("Cache: %d hits / %d misses (%.1f%% hit ratio)%n",
                s.getCacheHits(), s.getCacheMisses(), s.getHitRatio());
        System.out.printf("Throughput: %.1f req/s (last %d s)%n",
                s.getThroughputPerSecond(), THROUGHPUT_WINDOW_MILLIS / 1000);
        System.out.printf("Latency (last %d requests): avg %.1f ms | p50 %.1f | p95 %.1f | p99 %.1f%n",
                s.getLatencySampleCount(), s.getAverageLatencyMillis(),
                s.getP50LatencyMillis(), s.getP95LatencyMillis(), s.getP99LatencyMillis());
        System.out.printf("  breakdown: queue %.1f ms + network %.1f ms + processing %.1f ms%n",
                s.getAverageQueueWaitMillis(), s.getAverageNetworkMillis(), s.getAverageProcessingMillis());
        System.out.println("============================\n");
    }

    private void pruneCompletions(long nowNanos) {
        long cutoff = nowNanos - THROUGHPUT_WINDOW_MILLIS * NANOS_PER_MILLI;
        while (!completionTimes.isEmpty() && completionTimes.peekFirst() <= cutoff) {
            completionTimes.removeFirst();
        }
    }

    private double mean(long[] samples) {
        if (sampleCount == 0) {
            return 0;
        }
        long sum = 0;
        for (int i = 0; i < sampleCount; i++) {
            sum += samples[i];
        }
        return (double) sum / sampleCount;
    }

    /** Nearest-rank percentile of an ascending array. */
    static double percentile(long[] sortedAscending, int p) {
        if (sortedAscending.length == 0) {
            return 0;
        }
        int rank = (int) Math.ceil(p / 100.0 * sortedAscending.length);
        return sortedAscending[Math.max(0, rank - 1)];
    }

    private static double toMillis(double nanos) {
        return nanos / NANOS_PER_MILLI;
    }
}
