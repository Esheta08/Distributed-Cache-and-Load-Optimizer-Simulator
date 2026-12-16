package config;

import cache.CachePolicy;
import loadbalancer.Strategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationConfigTest {

    @Test
    void bundledDefaultsDescribeTheStandardNetwork() {
        SimulationConfig config = SimulationConfig.defaults();

        assertEquals(19, config.links().size());
        assertEquals(10, config.nodes().size());
        assertEquals(List.of(2, 4, 5, 7), config.serverNodes());
        assertEquals(List.of(0, 1, 3, 6, 8, 9), config.clientNodes());
        assertEquals(5, config.cacheCapacity());
        assertEquals(CachePolicy.LFU, config.cachePolicy());
        assertEquals(Strategy.LATENCY_AWARE, config.strategy());
        assertEquals(5, config.loadWeight());
        assertEquals(0.01, config.failureProbability());
        assertEquals(5000, config.recoveryMillis());
        assertEquals(100, config.queueCapacity());
        assertEquals(6, config.workerThreads());
        assertEquals(10, config.initialRatePerSecond());
        assertEquals(100, config.keyCount());
        assertEquals(1.0, config.zipfExponent());
        assertNull(config.seed(), "unseeded by default");
        assertEquals(new loadbalancer.HealthSettings(1000, 3, 2000), config.health());
    }

    @Test
    void readsPolicyStrategySkewAndSeed(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("mine.properties");
        Files.writeString(file, "servers.cachePolicy = ARC\nbalancer.strategy = round-robin\n"
                + "generator.zipfExponent = 0\ngenerator.seed = 1234\n");

        SimulationConfig config = SimulationConfig.load(file);

        assertEquals(CachePolicy.ARC, config.cachePolicy());
        assertEquals(Strategy.ROUND_ROBIN, config.strategy());
        assertEquals(0.0, config.zipfExponent());
        assertEquals(1234L, config.seed());
    }

    @Test
    void withReplacesOnlyPolicyAndStrategy() {
        SimulationConfig base = SimulationConfig.defaults().withSeed(9);
        SimulationConfig changed = base.with(CachePolicy.LRU, Strategy.CONSISTENT_HASH);

        assertEquals(CachePolicy.LRU, changed.cachePolicy());
        assertEquals(Strategy.CONSISTENT_HASH, changed.strategy());
        assertEquals(base.links(), changed.links());
        assertEquals(9L, changed.seed());
        assertEquals(base.keyCount(), changed.keyCount());
    }

    @Test
    void rejectsUnknownPolicyStrategyAndBadSkewOrSeed() {
        assertInvalid("servers.cachePolicy", "servers.cachePolicy", "fifo");
        assertInvalid("balancer.strategy", "balancer.strategy", "fastest");
        assertInvalid("generator.zipfExponent", "generator.zipfExponent", "-0.5");
        assertInvalid("generator.seed", "generator.seed", "abc");
        assertInvalid("health.checkMillis", "health.checkMillis", "-5");
        assertInvalid("breaker.failureThreshold", "breaker.failureThreshold", "0");
        assertInvalid("breaker.openMillis", "breaker.openMillis", "0");
    }

    @Test
    void aSettingsFileOverridesOnlyTheKeysItSets(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("mine.properties");
        Files.writeString(file, "servers.cacheCapacity = 8\nworkers.threads=2\n");

        SimulationConfig config = SimulationConfig.load(file);

        assertEquals(8, config.cacheCapacity());
        assertEquals(2, config.workerThreads());
        assertEquals(SimulationConfig.defaults().links(), config.links());
        assertEquals(List.of(2, 4, 5, 7), config.serverNodes());
    }

    @Test
    void aSettingsFileCanReplaceTheNetwork(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("triangle.properties");
        Files.writeString(file, "network.links = 0-1:3, 1-2:4, 0-2:9\nservers.nodes = 1\n");

        SimulationConfig config = SimulationConfig.load(file);

        assertEquals(List.of(0, 1, 2), List.copyOf(config.nodes()));
        assertEquals(List.of(0, 2), config.clientNodes());
        assertEquals(new SimulationConfig.Link(1, 2, 4), config.links().get(1));
    }

    @Test
    void rejectsServerOnUnknownNode() {
        assertInvalid("servers.nodes", "servers.nodes", "42");
    }

    @Test
    void rejectsServersOnEveryNode() {
        Properties p = defaultsWith("network.links", "0-1:1");
        p.setProperty("servers.nodes", "0, 1");
        assertMessageMentions(p, "no client node");
    }

    @Test
    void rejectsMalformedLink() {
        assertInvalid("network.links", "network.links", "0-1:4, 2to3:5");
    }

    @Test
    void rejectsSelfLink() {
        assertInvalid("network.links", "network.links", "0-1:4, 2-2:5");
    }

    @Test
    void rejectsDuplicateLinkInEitherDirection() {
        assertInvalid("network.links", "network.links", "0-1:4, 1-0:5");
    }

    @Test
    void rejectsNonPositiveLatency() {
        assertInvalid("network.links", "network.links", "0-1:0");
    }

    @Test
    void rejectsOutOfRangeValues() {
        assertInvalid("balancer.failureProbability", "balancer.failureProbability", "1.5");
        assertInvalid("generator.ratePerSecond", "generator.ratePerSecond", "99");
        assertInvalid("workers.threads", "workers.threads", "0");
        assertInvalid("servers.cacheCapacity", "servers.cacheCapacity", "0");
        assertInvalid("queue.capacity", "queue.capacity", "-1");
    }

    @Test
    void rejectsNonNumbers() {
        assertInvalid("queue.capacity", "queue.capacity", "lots");
    }

    @Test
    void rejectsMissingKey() {
        Properties p = defaultsWith("network.links", "0-1:1, 1-2:1");
        p.setProperty("servers.nodes", "1");
        p.remove("generator.keyCount");
        assertMessageMentions(p, "generator.keyCount");
    }

    private static void assertInvalid(String expectedKeyInMessage, String key, String value) {
        Properties p = defaultsWith(key, value);
        assertMessageMentions(p, expectedKeyInMessage);
    }

    private static void assertMessageMentions(Properties p, String text) {
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> SimulationConfig.fromProperties(p));
        assertTrue(e.getMessage().contains(text), "message was: " + e.getMessage());
    }

    /** The bundled defaults as a flat, editable copy, with one key replaced. */
    private static Properties defaultsWith(String key, String value) {
        Properties p = new Properties();
        try (var in = SimulationConfig.class.getResourceAsStream(SimulationConfig.DEFAULTS_RESOURCE)) {
            p.load(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        p.setProperty(key, value);
        return p;
    }
}
