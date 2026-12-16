package loadbalancer;

/**
 * How the load balancer detects failed servers.
 *
 * @param checkMillis      health check interval; 0 turns health checks off (request failures only)
 * @param failureThreshold failed requests in a row that open a server's circuit breaker
 * @param openMillis       how long an open breaker keeps a server out of rotation before a trial
 */
public record HealthSettings(long checkMillis, int failureThreshold, long openMillis) {

    public static final HealthSettings DEFAULT = new HealthSettings(1000, 3, 2000);

    public HealthSettings {
        if (checkMillis < 0) {
            throw new IllegalArgumentException("health.checkMillis: must be >= 0, got " + checkMillis);
        }
        if (failureThreshold < 1) {
            throw new IllegalArgumentException("breaker.failureThreshold: must be >= 1, got " + failureThreshold);
        }
        if (openMillis < 1) {
            throw new IllegalArgumentException("breaker.openMillis: must be >= 1, got " + openMillis);
        }
    }
}
