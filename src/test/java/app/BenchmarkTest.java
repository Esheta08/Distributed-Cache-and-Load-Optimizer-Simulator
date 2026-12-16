package app;

import cache.CachePolicy;
import config.SimulationConfig;
import loadbalancer.Strategy;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BenchmarkTest {

    @Test
    void runsEveryCombinationAndExportsThem() {
        PrintStream before = System.out;
        ByteArrayOutputStream progress = new ByteArrayOutputStream();

        List<Benchmark.Result> results =
                Benchmark.run(SimulationConfig.defaults().withSeed(5), 2, new PrintStream(progress));

        assertSame(before, System.out, "console output is restored");
        int combinations = CachePolicy.values().length * Strategy.values().length;
        assertEquals(combinations, results.size());
        Set<String> names = results.stream()
                .map(r -> r.policy().id() + "/" + r.strategy().id())
                .collect(Collectors.toSet());
        assertEquals(combinations, names.size(), "each combination exactly once");
        assertTrue(results.stream().allMatch(r -> r.metrics().getCompletedRequests() > 0));
        assertTrue(progress.toString().contains("2 / 2 s"));

        String csv = Benchmark.csv(results);
        String[] lines = csv.split("\n");
        assertEquals(combinations + 1, lines.length);
        assertTrue(lines[0].startsWith("cache_policy,strategy,"));
        int columns = lines[0].split(",").length;
        for (String line : lines) {
            assertEquals(columns, line.split(",").length, line);
        }

        String table = Benchmark.table(results);
        assertTrue(table.contains("consistent-hash"));
        assertTrue(Benchmark.highlights(results).contains("highest hit ratio"));
    }
}
