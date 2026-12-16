package loadbalancer;

import java.util.Locale;

/** The server-selection strategies the load balancer can use, by their settings-file name. */
public enum Strategy {

    LATENCY_AWARE("latency-aware", "latency + load score"),
    LEAST_CONNECTIONS("least-connections", "fewest requests in flight"),
    ROUND_ROBIN("round-robin", "servers in turn"),
    CONSISTENT_HASH("consistent-hash", "same key, same server");

    private final String id;
    private final String description;

    Strategy(String id, String description) {
        this.id = id;
        this.description = description;
    }

    /** Name used in settings files and reports, e.g. {@code round-robin}. */
    public String id() {
        return id;
    }

    public String description() {
        return description;
    }

    /** @param loadWeight used by {@link #LATENCY_AWARE} only */
    public BalancingStrategy create(int loadWeight) {
        return switch (this) {
            case LATENCY_AWARE -> new LatencyAwareStrategy(loadWeight);
            case LEAST_CONNECTIONS -> new LeastConnectionsStrategy();
            case ROUND_ROBIN -> new RoundRobinStrategy();
            case CONSISTENT_HASH -> new ConsistentHashStrategy();
        };
    }

    public static Strategy fromId(String id) {
        String wanted = id.trim().toLowerCase(Locale.ROOT);
        for (Strategy s : values()) {
            if (s.id.equals(wanted)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown strategy \"" + id
                + "\" (expected latency-aware, least-connections, round-robin or consistent-hash)");
    }
}
