package app;

import cache.CachePolicy;
import config.SimulationConfig;
import loadbalancer.Strategy;
import metrics.Metrics;
import metrics.MetricsSnapshot;
import monitoring.ServerSnapshot;
import monitoring.SystemMonitor;
import simulation.SimulationEngine;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

/**
 * Runs every cache policy with every balancing strategy on the same seeded traffic, side by
 * side, then prints a comparison table and writes it as CSV.
 *
 * <pre>
 * java -cp target/&lt;jar&gt; app.Benchmark [settings.properties] [--seconds N] [--csv results.csv]
 * </pre>
 *
 * All runs happen at the same time, so the whole benchmark takes about {@code --seconds}
 * (default {@value #DEFAULT_SECONDS}). Each run is a real-time simulation with its own servers,
 * queue and workers; only the cache policy and strategy differ.
 */
public final class Benchmark {

    static final int DEFAULT_SECONDS = 60;
    static final long DEFAULT_SEED = 42;
    static final String DEFAULT_CSV = "benchmark-results.csv";

    /** Large enough that latency percentiles cover every request in a run. */
    private static final int LATENCY_WINDOW = 1_000_000;

    /** One finished run. */
    record Result(CachePolicy policy, Strategy strategy, double seconds, MetricsSnapshot metrics,
                  List<ServerSnapshot> servers) {

        double throughput() {
            return metrics.getCompletedRequests() / seconds;
        }

        /** Share of completed requests handled by the busiest server: 1/servers is perfectly even. */
        double busiestServerShare() {
            long total = 0;
            long max = 0;
            for (ServerSnapshot s : servers) {
                total += s.getProcessedRequests();
                max = Math.max(max, s.getProcessedRequests());
            }
            return total == 0 ? 0 : 100.0 * max / total;
        }
    }

    private Benchmark() {
    }

    public static void main(String[] args) {
        Path settings = null;
        int seconds = DEFAULT_SECONDS;
        Path csv = Path.of(DEFAULT_CSV);
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--seconds" -> seconds = parseSeconds(value(args, ++i, "--seconds"));
                    case "--csv" -> csv = Path.of(value(args, ++i, "--csv"));
                    case "-h", "--help" -> {
                        System.out.println(usage());
                        return;
                    }
                    default -> {
                        if (args[i].startsWith("--") || settings != null) {
                            throw new IllegalArgumentException("unexpected argument " + args[i]);
                        }
                        settings = Path.of(args[i]);
                    }
                }
            }
            if (seconds < 1) {
                throw new IllegalArgumentException("--seconds must be at least 1");
            }
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage() + "\n" + usage());
            System.exit(2);
            return;
        }

        SimulationConfig config;
        try {
            config = settings != null ? SimulationConfig.load(settings) : SimulationConfig.defaults();
        } catch (NoSuchFileException e) {
            System.err.println("Settings file not found: " + settings);
            System.exit(2);
            return;
        } catch (IOException e) {
            System.err.println("Cannot read settings file " + settings + ": " + e.getMessage());
            System.exit(2);
            return;
        } catch (IllegalArgumentException e) {
            System.err.println("Invalid settings: " + e.getMessage());
            System.exit(2);
            return;
        }
        if (config.seed() == null) {
            config = config.withSeed(DEFAULT_SEED);   // every run must see the same traffic
        }

        PrintStream out = System.out;
        out.printf(Locale.ENGLISH, "Benchmark: %d cache policies x %d strategies, %d s each, all at once%n",
                CachePolicy.values().length, Strategy.values().length, seconds);
        out.printf(Locale.ENGLISH, "Traffic: %d req/s, %d keys (Zipf %.2f), seed %d | %d servers x %d cache entries"
                        + " | failure chance %.3f%n%n",
                config.initialRatePerSecond(), config.keyCount(), config.zipfExponent(), config.seed(),
                config.serverNodes().size(), config.cacheCapacity(), config.failureProbability());

        List<Result> results = run(config, seconds, out);

        out.println();
        out.print(table(results));
        out.println();
        out.print(highlights(results));

        try {
            Files.writeString(csv, csv(results), StandardCharsets.UTF_8);
            out.println("\nCSV written to " + csv.toAbsolutePath());
        } catch (IOException e) {
            System.err.println("Cannot write " + csv + ": " + e.getMessage());
            System.exit(1);
        }
        System.exit(0);   // don't wait on any worker still finishing an interrupted request
    }

    /** Runs every combination at once for {@code seconds}. Console output from the runs is muted. */
    static List<Result> run(SimulationConfig base, int seconds, PrintStream progress) {
        List<SimulationEngine> engines = new ArrayList<>();
        for (CachePolicy policy : CachePolicy.values()) {
            for (Strategy strategy : Strategy.values()) {
                engines.add(new SimulationEngine(base.with(policy, strategy),
                        new Metrics(System::nanoTime, LATENCY_WINDOW)));
            }
        }

        PrintStream realOut = System.out;
        SystemMonitor.setEnabled(false);
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        List<Result> results = new ArrayList<>();
        try {
            long start = System.nanoTime();
            engines.forEach(SimulationEngine::start);

            for (int elapsed = 0; elapsed < seconds; ) {
                int step = Math.min(5, seconds - elapsed);
                Thread.sleep(step * 1000L);
                elapsed += step;
                progress.printf(Locale.ENGLISH, "  %3d / %d s%n", elapsed, seconds);
            }

            double actualSeconds = (System.nanoTime() - start) / 1e9;
            for (SimulationEngine engine : engines) {   // snapshot all before stopping any
                results.add(new Result(engine.config().cachePolicy(), engine.config().strategy(), actualSeconds,
                        engine.metrics().snapshot(), engine.balancer().getServerSnapshots()));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            engines.forEach(SimulationEngine::stop);
            System.setOut(realOut);
            SystemMonitor.setEnabled(true);
        }
        return results;
    }

    static String table(List<Result> results) {
        StringBuilder sb = new StringBuilder();
        String header = String.format(Locale.ENGLISH,
                "%-5s %-17s %6s %6s %8s %7s %7s %7s %7s %6s %8s %7s %6s%n",
                "cache", "strategy", "done", "hit %", "avg ms", "p50", "p95", "p99", "net ms", "req/s",
                "busiest%", "dropped", "full");
        sb.append(header);
        sb.append("-".repeat(header.length() - 1)).append('\n');
        for (Result r : results) {
            MetricsSnapshot m = r.metrics();
            sb.append(String.format(Locale.ENGLISH,
                    "%-5s %-17s %6d %6.1f %8.1f %7.1f %7.1f %7.1f %7.1f %6.1f %8.1f %7d %6d%n",
                    r.policy().id(), r.strategy().id(), m.getCompletedRequests(), m.getHitRatio(),
                    m.getAverageLatencyMillis(), m.getP50LatencyMillis(), m.getP95LatencyMillis(),
                    m.getP99LatencyMillis(), m.getAverageNetworkMillis(), r.throughput(),
                    r.busiestServerShare(), m.getDroppedRequests(), m.getRejectedRequests()));
        }
        sb.append("\nhit %: cache hit ratio | p50/p95/p99: end-to-end latency percentiles (ms) | net ms: average"
                + " network time\nbusiest%: share of requests on the busiest server | full: rejected because the"
                + " queue was full\n");
        return sb.toString();
    }

    static String highlights(List<Result> results) {
        StringBuilder sb = new StringBuilder("Best per metric:\n");
        best(sb, results, "highest hit ratio", r -> r.metrics().getHitRatio(), true, "%.1f%%");
        best(sb, results, "lowest average latency", r -> r.metrics().getAverageLatencyMillis(), false, "%.1f ms");
        best(sb, results, "lowest p95 latency", r -> r.metrics().getP95LatencyMillis(), false, "%.1f ms");
        best(sb, results, "lowest network time", r -> r.metrics().getAverageNetworkMillis(), false, "%.1f ms");
        best(sb, results, "most even load", Result::busiestServerShare, false, "%.1f%% on busiest server");
        return sb.toString();
    }

    private static void best(StringBuilder sb, List<Result> results, String label,
                             ToDoubleFunction<Result> metric, boolean highest, String format) {
        Comparator<Result> order = Comparator.comparingDouble(metric);
        Result best = results.stream().max(highest ? order : order.reversed()).orElseThrow();
        sb.append(String.format(Locale.ENGLISH, "  %-23s %s + %s  (" + format + ")%n",
                label + ":", best.policy().id(), best.strategy().id(), metric.applyAsDouble(best)));
    }

    static String csv(List<Result> results) {
        StringBuilder sb = new StringBuilder("cache_policy,strategy,seconds,completed,hit_ratio_pct,avg_ms,p50_ms,"
                + "p95_ms,p99_ms,avg_queue_ms,avg_network_ms,avg_processing_ms,throughput_per_s,"
                + "busiest_server_pct,retries,failed_attempts,dropped,rejected\n");
        for (Result r : results) {
            MetricsSnapshot m = r.metrics();
            sb.append(String.format(Locale.ENGLISH,
                    "%s,%s,%.1f,%d,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%d,%d,%d,%d%n",
                    r.policy().id(), r.strategy().id(), r.seconds(), m.getCompletedRequests(), m.getHitRatio(),
                    m.getAverageLatencyMillis(), m.getP50LatencyMillis(), m.getP95LatencyMillis(),
                    m.getP99LatencyMillis(), m.getAverageQueueWaitMillis(), m.getAverageNetworkMillis(),
                    m.getAverageProcessingMillis(), r.throughput(), r.busiestServerShare(), m.getRetries(),
                    m.getFailedAttempts(), m.getDroppedRequests(), m.getRejectedRequests()));
        }
        return sb.toString();
    }

    private static int parseSeconds(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--seconds: \"" + text + "\" is not a whole number");
        }
    }

    private static String value(String[] args, int i, String flag) {
        if (i >= args.length) {
            throw new IllegalArgumentException(flag + " needs a value");
        }
        return args[i];
    }

    private static String usage() {
        return "Usage: java -cp <jar> app.Benchmark [settings.properties] [--seconds N] [--csv file]\n"
                + "  Runs every cache policy with every balancing strategy on the same traffic and compares them.\n"
                + "  --seconds  length of each run (all run at once), default " + DEFAULT_SECONDS + "\n"
                + "  --csv      where to write results, default " + DEFAULT_CSV;
    }
}
