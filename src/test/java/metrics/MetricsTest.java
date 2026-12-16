package metrics;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MetricsTest {

    private static final long MS = 1_000_000L;
    private static final double EPSILON = 1e-9;

    @Test
    void nearestRankPercentiles() {
        long[] samples = new long[100];
        for (int i = 0; i < 100; i++) {
            samples[i] = (i + 1) * MS;
        }
        assertEquals(50 * MS, Metrics.percentile(samples, 50), EPSILON);
        assertEquals(95 * MS, Metrics.percentile(samples, 95), EPSILON);
        assertEquals(99 * MS, Metrics.percentile(samples, 99), EPSILON);
        assertEquals(0, Metrics.percentile(new long[0], 50), EPSILON);
    }

    @Test
    void countsAndLatencyStatistics() {
        AtomicLong clock = new AtomicLong();
        Metrics metrics = new Metrics(clock::get);

        // Request i takes i ms end to end: 0 queue + 2 network + (i - 2) processing. Every 4th hits.
        for (int i = 1; i <= 100; i++) {
            clock.addAndGet(10 * MS);
            metrics.recordCompletion(i % 4 == 0, 0, 2 * MS, (i - 2) * MS);
        }
        metrics.recordRejected();
        metrics.recordDropped();
        metrics.recordDropped();
        metrics.recordRetry();

        MetricsSnapshot s = metrics.snapshot();
        assertEquals(100, s.getCompletedRequests());
        assertEquals(25, s.getCacheHits());
        assertEquals(75, s.getCacheMisses());
        assertEquals(25.0, s.getHitRatio(), EPSILON);
        assertEquals(1, s.getRejectedRequests());
        assertEquals(2, s.getDroppedRequests());
        assertEquals(1, s.getRetries());
        assertEquals(100, s.getLatencySampleCount());
        assertEquals(50.5, s.getAverageLatencyMillis(), EPSILON);
        assertEquals(50, s.getP50LatencyMillis(), EPSILON);
        assertEquals(95, s.getP95LatencyMillis(), EPSILON);
        assertEquals(99, s.getP99LatencyMillis(), EPSILON);
        assertEquals(2.0, s.getAverageNetworkMillis(), EPSILON);
        assertEquals(s.getAverageLatencyMillis(),
                s.getAverageQueueWaitMillis() + s.getAverageNetworkMillis() + s.getAverageProcessingMillis(),
                EPSILON);
    }

    @Test
    void throughputUsesElapsedTimeUntilTheWindowFills() {
        AtomicLong clock = new AtomicLong();
        Metrics metrics = new Metrics(clock::get);

        for (int i = 0; i < 100; i++) {
            clock.addAndGet(10 * MS);                // 100 completions over 1 s
            metrics.recordCompletion(true, 0, 0, MS);
        }
        assertEquals(100.0, metrics.snapshot().getThroughputPerSecond(), EPSILON);
    }

    @Test
    void throughputOnlyCountsTheRecentWindow() {
        AtomicLong clock = new AtomicLong();
        Metrics metrics = new Metrics(clock::get);

        clock.addAndGet(Metrics.THROUGHPUT_WINDOW_MILLIS * MS);   // window already full
        for (int i = 0; i < 50; i++) {
            metrics.recordCompletion(true, 0, 0, MS);
        }
        assertEquals(50.0 / (Metrics.THROUGHPUT_WINDOW_MILLIS / 1000.0),
                metrics.snapshot().getThroughputPerSecond(), EPSILON);

        clock.addAndGet(Metrics.THROUGHPUT_WINDOW_MILLIS * MS);   // all of them age out
        assertEquals(0.0, metrics.snapshot().getThroughputPerSecond(), EPSILON);
    }

    @Test
    void latencyWindowKeepsOnlyRecentRequests() {
        Metrics metrics = new Metrics(new AtomicLong()::get);

        for (int i = 0; i < Metrics.LATENCY_WINDOW; i++) {
            metrics.recordCompletion(true, 0, 0, 1000 * MS);
        }
        for (int i = 0; i < Metrics.LATENCY_WINDOW; i++) {
            metrics.recordCompletion(true, 0, 0, MS);
        }

        MetricsSnapshot s = metrics.snapshot();
        assertEquals(1.0, s.getP99LatencyMillis(), EPSILON);
        assertEquals(Metrics.LATENCY_WINDOW, s.getLatencySampleCount());
        assertEquals(2 * Metrics.LATENCY_WINDOW, s.getCompletedRequests());
    }

    @Test
    void customLatencyWindowKeepsThatManySamples() {
        Metrics metrics = new Metrics(new AtomicLong()::get, 5000);
        for (int i = 0; i < 3000; i++) {
            metrics.recordCompletion(false, 0, 0, MS);
        }
        assertEquals(3000, metrics.snapshot().getLatencySampleCount());
    }

    @Test
    void resetClearsEverything() {
        AtomicLong clock = new AtomicLong();
        Metrics metrics = new Metrics(clock::get);
        clock.addAndGet(1000 * MS);
        metrics.recordCompletion(true, MS, MS, MS);
        metrics.recordFailedAttempt();
        metrics.recordRetry();
        metrics.recordDropped();
        metrics.recordRejected();

        metrics.reset();
        clock.addAndGet(500 * MS);
        metrics.recordCompletion(false, 0, 0, 4 * MS);

        MetricsSnapshot s = metrics.snapshot();
        assertEquals(1, s.getCompletedRequests());
        assertEquals(0, s.getCacheHits());
        assertEquals(0, s.getFailedAttempts());
        assertEquals(0, s.getRetries() + s.getDroppedRequests() + s.getRejectedRequests());
        assertEquals(1, s.getLatencySampleCount());
        assertEquals(4.0, s.getAverageLatencyMillis(), EPSILON);
        assertEquals(2.0, s.getThroughputPerSecond(), EPSILON, "1 completion in the 0.5 s since reset");
    }

    @Test
    void emptySnapshotIsAllZero() {
        MetricsSnapshot s = new Metrics(new AtomicLong()::get).snapshot();
        assertEquals(0, s.getCompletedRequests());
        assertEquals(0.0, s.getHitRatio(), EPSILON);
        assertEquals(0.0, s.getAverageLatencyMillis(), EPSILON);
        assertEquals(0.0, s.getThroughputPerSecond(), EPSILON);
    }
}
