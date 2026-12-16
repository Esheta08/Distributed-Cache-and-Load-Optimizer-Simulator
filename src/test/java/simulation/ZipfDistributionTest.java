package simulation;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZipfDistributionTest {

    @Test
    void exponentZeroIsUniform() {
        ZipfDistribution zipf = new ZipfDistribution(4, 0, new Random(1));
        for (int key = 1; key <= 4; key++) {
            assertEquals(0.25, zipf.probability(key), 1e-12);
        }
    }

    @Test
    void exponentOneMakesProbabilityInverselyProportionalToRank() {
        ZipfDistribution zipf = new ZipfDistribution(100, 1.0, new Random(1));
        assertEquals(2.0, zipf.probability(1) / zipf.probability(2), 1e-9);
        assertEquals(10.0, zipf.probability(1) / zipf.probability(10), 1e-9);
        double total = 0;
        for (int key = 1; key <= 100; key++) {
            total += zipf.probability(key);
        }
        assertEquals(1.0, total, 1e-9);
    }

    @Test
    void samplesStayInRangeAndMatchTheProbabilities() {
        ZipfDistribution zipf = new ZipfDistribution(100, 1.0, new Random(7));
        int[] counts = new int[101];
        int draws = 200_000;
        for (int i = 0; i < draws; i++) {
            int key = zipf.next();
            assertTrue(key >= 1 && key <= 100, "key " + key);
            counts[key]++;
        }
        for (int key : new int[] {1, 2, 10, 100}) {
            double expected = zipf.probability(key) * draws;
            assertEquals(expected, counts[key], Math.max(60, expected * 0.05), "key " + key);
        }
    }

    @Test
    void sameSeedGivesTheSameSequence() {
        ZipfDistribution a = new ZipfDistribution(50, 0.9, new Random(42));
        ZipfDistribution b = new ZipfDistribution(50, 0.9, new Random(42));
        for (int i = 0; i < 1000; i++) {
            assertEquals(a.next(), b.next());
        }
    }

    @Test
    void rejectsBadArguments() {
        assertThrows(IllegalArgumentException.class, () -> new ZipfDistribution(0, 1, new Random()));
        assertThrows(IllegalArgumentException.class, () -> new ZipfDistribution(5, -1, new Random()));
    }
}
