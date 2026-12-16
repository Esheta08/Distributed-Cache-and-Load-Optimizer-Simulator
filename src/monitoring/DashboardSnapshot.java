package monitoring;

import metrics.MetricsSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DashboardSnapshot {

    private final int queueSize;
    private final int queueCapacity;
    private final MetricsSnapshot metrics;
    private final boolean simulationPaused;
    private final int configuredRatePerSecond;
    private final List<ServerSnapshot> servers;
    private final List<SystemEvent> recentEvents;
    private final long capturedAtMillis;

    public DashboardSnapshot(
            int queueSize,
            int queueCapacity,
            MetricsSnapshot metrics,
            boolean simulationPaused,
            int configuredRatePerSecond,
            List<ServerSnapshot> servers,
            List<SystemEvent> recentEvents,
            long capturedAtMillis) {
        this.queueSize = queueSize;
        this.queueCapacity = queueCapacity;
        this.metrics = metrics;
        this.simulationPaused = simulationPaused;
        this.configuredRatePerSecond = configuredRatePerSecond;
        this.servers = Collections.unmodifiableList(new ArrayList<>(servers));
        this.recentEvents = Collections.unmodifiableList(new ArrayList<>(recentEvents));
        this.capturedAtMillis = capturedAtMillis;
    }

    public int getQueueSize() {
        return queueSize;
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    public MetricsSnapshot getMetrics() {
        return metrics;
    }

    public int getTotalRequests() {
        return metrics.getCompletedRequests();
    }

    public int getCacheHits() {
        return metrics.getCacheHits();
    }

    public int getCacheMisses() {
        return metrics.getCacheMisses();
    }

    public double getAverageLatency() {
        return metrics.getAverageLatencyMillis();
    }

    public double getHitRatio() {
        return metrics.getHitRatio();
    }

    public double getThroughputPerSecond() {
        return metrics.getThroughputPerSecond();
    }

    public boolean isSimulationPaused() {
        return simulationPaused;
    }

    public int getConfiguredRatePerSecond() {
        return configuredRatePerSecond;
    }

    public List<ServerSnapshot> getServers() {
        return servers;
    }

    public List<SystemEvent> getRecentEvents() {
        return recentEvents;
    }

    public long getCapturedAtMillis() {
        return capturedAtMillis;
    }
}
