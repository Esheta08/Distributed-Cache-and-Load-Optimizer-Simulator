package config;

import cache.CachePolicy;
import loadbalancer.HealthSettings;
import loadbalancer.Strategy;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Validated simulator settings. Defaults come from {@code simulator.properties} on the
 * classpath; an optional user file overrides any of them.
 */
public record SimulationConfig(
        List<Link> links,
        List<Integer> serverNodes,
        int cacheCapacity,
        CachePolicy cachePolicy,
        Strategy strategy,
        int loadWeight,
        double failureProbability,
        long recoveryMillis,
        HealthSettings health,
        int queueCapacity,
        int workerThreads,
        int initialRatePerSecond,
        int keyCount,
        double zipfExponent,
        Long seed) {

    public static final String DEFAULTS_RESOURCE = "/simulator.properties";

    /** Lowest and highest generator rate, in requests per second. */
    public static final int MIN_RATE = 1;
    public static final int MAX_RATE = 25;

    /** An undirected network link. */
    public record Link(int from, int to, int latencyMillis) {
    }

    /**
     * @param seed fixes the random traffic and failures so a run can be repeated; null means a
     *             different run every time
     */
    public SimulationConfig {
        links = List.copyOf(links);
        serverNodes = List.copyOf(serverNodes);
        Objects.requireNonNull(cachePolicy, "cachePolicy");
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(health, "health");
        validate(links, serverNodes, cacheCapacity, loadWeight, failureProbability, recoveryMillis,
                queueCapacity, workerThreads, initialRatePerSecond, keyCount);
        if (!(zipfExponent >= 0)) {
            throw new IllegalArgumentException("generator.zipfExponent: must be >= 0, got " + zipfExponent);
        }
    }

    /** This config with a different cache policy and balancing strategy. */
    public SimulationConfig with(CachePolicy newPolicy, Strategy newStrategy) {
        return new SimulationConfig(links, serverNodes, cacheCapacity, newPolicy, newStrategy, loadWeight,
                failureProbability, recoveryMillis, health, queueCapacity, workerThreads, initialRatePerSecond,
                keyCount, zipfExponent, seed);
    }

    /** This config with a fixed seed. */
    public SimulationConfig withSeed(long newSeed) {
        return new SimulationConfig(links, serverNodes, cacheCapacity, cachePolicy, strategy, loadWeight,
                failureProbability, recoveryMillis, health, queueCapacity, workerThreads, initialRatePerSecond,
                keyCount, zipfExponent, newSeed);
    }

    /** Bundled defaults only. */
    public static SimulationConfig defaults() {
        return fromProperties(loadDefaults());
    }

    /** Bundled defaults, with any keys in {@code overrides} replacing them. */
    public static SimulationConfig load(Path overrides) throws IOException {
        Properties merged = new Properties(loadDefaults());
        try (Reader reader = Files.newBufferedReader(overrides, StandardCharsets.UTF_8)) {
            merged.load(reader);
        }
        return fromProperties(merged);
    }

    /** Parses and validates settings. Every key must be present (directly or via defaults). */
    public static SimulationConfig fromProperties(Properties p) {
        return new SimulationConfig(
                parseLinks(required(p, "network.links")),
                parseIntList(p, "servers.nodes"),
                parseInt(p, "servers.cacheCapacity"),
                parseEnum(p, "servers.cachePolicy", CachePolicy::fromId),
                parseEnum(p, "balancer.strategy", Strategy::fromId),
                parseInt(p, "balancer.loadWeight"),
                parseDouble(p, "balancer.failureProbability"),
                parseLong(p, "balancer.recoveryMillis"),
                new HealthSettings(
                        parseLong(p, "health.checkMillis"),
                        parseInt(p, "breaker.failureThreshold"),
                        parseLong(p, "breaker.openMillis")),
                parseInt(p, "queue.capacity"),
                parseInt(p, "workers.threads"),
                parseInt(p, "generator.ratePerSecond"),
                parseInt(p, "generator.keyCount"),
                parseDouble(p, "generator.zipfExponent"),
                parseSeed(p, "generator.seed"));
    }

    /** Every node that appears in a link, in ascending order. */
    public Set<Integer> nodes() {
        Set<Integer> nodes = new TreeSet<>();
        for (Link link : links) {
            nodes.add(link.from());
            nodes.add(link.to());
        }
        return Collections.unmodifiableSet(nodes);
    }

    /** Nodes without a server: where requests enter the network. */
    public List<Integer> clientNodes() {
        List<Integer> clients = new ArrayList<>(nodes());
        clients.removeAll(serverNodes);
        return Collections.unmodifiableList(clients);
    }

    private static Properties loadDefaults() {
        Properties defaults = new Properties();
        try (InputStream in = SimulationConfig.class.getResourceAsStream(DEFAULTS_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("bundled " + DEFAULTS_RESOURCE + " is missing");
            }
            defaults.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read bundled " + DEFAULTS_RESOURCE, e);
        }
        return defaults;
    }

    private static void validate(
            List<Link> links,
            List<Integer> serverNodes,
            int cacheCapacity,
            int loadWeight,
            double failureProbability,
            long recoveryMillis,
            int queueCapacity,
            int workerThreads,
            int initialRatePerSecond,
            int keyCount) {

        if (links.isEmpty()) {
            throw new IllegalArgumentException("network.links: at least one link is required");
        }
        Set<String> seen = new LinkedHashSet<>();
        Set<Integer> nodes = new TreeSet<>();
        for (Link link : links) {
            if (link.from() < 0 || link.to() < 0) {
                throw new IllegalArgumentException("network.links: node ids must be >= 0, got " + describe(link));
            }
            if (link.from() == link.to()) {
                throw new IllegalArgumentException("network.links: a node cannot link to itself: " + describe(link));
            }
            if (link.latencyMillis() <= 0) {
                throw new IllegalArgumentException("network.links: latency must be > 0 ms: " + describe(link));
            }
            String key = Math.min(link.from(), link.to()) + "-" + Math.max(link.from(), link.to());
            if (!seen.add(key)) {
                throw new IllegalArgumentException("network.links: duplicate link " + key);
            }
            nodes.add(link.from());
            nodes.add(link.to());
        }

        if (serverNodes.isEmpty()) {
            throw new IllegalArgumentException("servers.nodes: at least one server is required");
        }
        if (new LinkedHashSet<>(serverNodes).size() != serverNodes.size()) {
            throw new IllegalArgumentException("servers.nodes: duplicate node in " + serverNodes);
        }
        for (int node : serverNodes) {
            if (!nodes.contains(node)) {
                throw new IllegalArgumentException("servers.nodes: node " + node + " is not in any network link");
            }
        }
        if (serverNodes.size() == nodes.size()) {
            throw new IllegalArgumentException(
                    "servers.nodes: every node has a server, so there is no client node for requests to enter from");
        }

        requireAtLeast("servers.cacheCapacity", cacheCapacity, 1);
        requireAtLeast("balancer.loadWeight", loadWeight, 0);
        if (failureProbability < 0 || failureProbability > 1) {
            throw new IllegalArgumentException(
                    "balancer.failureProbability: must be between 0 and 1, got " + failureProbability);
        }
        requireAtLeast("balancer.recoveryMillis", recoveryMillis, 1);
        requireAtLeast("queue.capacity", queueCapacity, 1);
        requireAtLeast("workers.threads", workerThreads, 1);
        if (initialRatePerSecond < MIN_RATE || initialRatePerSecond > MAX_RATE) {
            throw new IllegalArgumentException("generator.ratePerSecond: must be " + MIN_RATE + "-" + MAX_RATE
                    + ", got " + initialRatePerSecond);
        }
        requireAtLeast("generator.keyCount", keyCount, 1);
    }

    private static void requireAtLeast(String key, long value, long min) {
        if (value < min) {
            throw new IllegalArgumentException(key + ": must be >= " + min + ", got " + value);
        }
    }

    private static String describe(Link link) {
        return link.from() + "-" + link.to() + ":" + link.latencyMillis();
    }

    private static String required(Properties p, String key) {
        String value = p.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(key + ": missing");
        }
        return value.trim();
    }

    private static List<Link> parseLinks(String value) {
        List<Link> links = new ArrayList<>();
        for (String part : value.split(",")) {
            String token = part.trim();
            if (token.isEmpty()) {
                continue;
            }
            // nodeA-nodeB:latency
            String[] endpointsAndLatency = token.split(":");
            String[] endpoints = endpointsAndLatency[0].split("-");
            if (endpointsAndLatency.length != 2 || endpoints.length != 2) {
                throw new IllegalArgumentException(
                        "network.links: expected \"nodeA-nodeB:latencyMs\", got \"" + token + "\"");
            }
            try {
                links.add(new Link(
                        Integer.parseInt(endpoints[0].trim()),
                        Integer.parseInt(endpoints[1].trim()),
                        Integer.parseInt(endpointsAndLatency[1].trim())));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "network.links: expected \"nodeA-nodeB:latencyMs\", got \"" + token + "\"");
            }
        }
        return links;
    }

    private static List<Integer> parseIntList(Properties p, String key) {
        List<Integer> values = new ArrayList<>();
        for (String part : required(p, key).split(",")) {
            String token = part.trim();
            if (token.isEmpty()) {
                continue;
            }
            try {
                values.add(Integer.parseInt(token));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(key + ": \"" + token + "\" is not a whole number");
            }
        }
        return values;
    }

    private static int parseInt(Properties p, String key) {
        String value = required(p, key);
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + ": \"" + value + "\" is not a whole number");
        }
    }

    private static long parseLong(Properties p, String key) {
        String value = required(p, key);
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + ": \"" + value + "\" is not a whole number");
        }
    }

    private static <T> T parseEnum(Properties p, String key, Function<String, T> fromId) {
        try {
            return fromId.apply(required(p, key));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(key + ": " + e.getMessage());
        }
    }

    /** Blank or "random" means unseeded. */
    private static Long parseSeed(Properties p, String key) {
        String value = p.getProperty(key, "").trim();
        if (value.isEmpty() || value.equalsIgnoreCase("random")) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + ": \"" + value + "\" is not a whole number or \"random\"");
        }
    }

    private static double parseDouble(Properties p, String key) {
        String value = required(p, key);
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + ": \"" + value + "\" is not a number");
        }
    }
}
