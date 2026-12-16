package simulation;

import java.util.Arrays;
import java.util.Random;

/**
 * Draws keys 1..n where key k has probability proportional to 1 / k^exponent: a few keys are
 * very popular and the rest form a long tail, as in real cache traffic. Exponent 0 is uniform;
 * around 1 is typical of web workloads. Not thread-safe unless the {@link Random} is shared safely.
 */
public final class ZipfDistribution {

    private final double[] cumulative;
    private final double exponent;
    private final Random random;

    public ZipfDistribution(int n, double exponent, Random random) {
        if (n < 1) {
            throw new IllegalArgumentException("n must be at least 1");
        }
        if (exponent < 0 || Double.isNaN(exponent)) {
            throw new IllegalArgumentException("exponent must be >= 0");
        }
        this.exponent = exponent;
        this.random = random;
        this.cumulative = new double[n];
        double sum = 0;
        for (int k = 1; k <= n; k++) {
            sum += 1.0 / Math.pow(k, exponent);
            cumulative[k - 1] = sum;
        }
        for (int i = 0; i < n; i++) {
            cumulative[i] /= sum;
        }
        cumulative[n - 1] = 1.0;    // guard against rounding leaving the last bucket short
    }

    /** @return a key in 1..n */
    public int next() {
        double u = random.nextDouble();
        int i = Arrays.binarySearch(cumulative, u);
        // Not found: insertion point is the first bucket whose cumulative value exceeds u.
        return (i >= 0 ? i + 1 : -i - 1) + 1;
    }

    /** Probability of {@code key} (1-based). */
    public double probability(int key) {
        return cumulative[key - 1] - (key == 1 ? 0 : cumulative[key - 2]);
    }

    public int size() {
        return cumulative.length;
    }

    public double exponent() {
        return exponent;
    }
}
