package cache;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ARCCacheTest {

    @Test
    void missThenHit() {
        ARCCache cache = new ARCCache(2);
        assertEquals(-1, cache.get(1));
        cache.put(1, 10);
        assertEquals(10, cache.get(1));
    }

    @Test
    void neverHoldsMoreThanCapacityOrRemembersMoreThanItShould() {
        ARCCache cache = new ARCCache(4);
        java.util.Random random = new java.util.Random(1);
        for (int i = 0; i < 10_000; i++) {
            int key = random.nextInt(30);
            if (cache.get(key) == -1) {
                cache.put(key, key);
            }
            assertTrue(cache.size() <= 4, "size " + cache.size());
            assertTrue(cache.size() + cache.ghostSize() <= 8, "cache + ghosts " + (cache.size() + cache.ghostSize()));
        }
    }

    @Test
    void frequentlyUsedKeysSurviveAOneTimeScan() {
        ARCCache arc = new ARCCache(4);
        LRUCache lru = new LRUCache(4);
        for (Cache cache : new Cache[] {arc, lru}) {
            for (int round = 0; round < 3; round++) {          // keys 1 and 2 become frequent
                for (int key = 1; key <= 2; key++) {
                    if (cache.get(key) == -1) {
                        cache.put(key, key);
                    }
                }
            }
            for (int key = 100; key < 110; key++) {            // a scan of keys used once
                cache.put(key, key);
            }
        }

        assertEquals(1, arc.get(1), "ARC keeps the frequent keys");
        assertEquals(2, arc.get(2));
        assertEquals(-1, lru.get(1), "LRU loses them to the scan");
    }

    @Test
    void ghostHitInRecencyListGrowsTheRecencyTarget() {
        ARCCache cache = new ARCCache(2);
        cache.put(1, 1);
        cache.put(2, 2);
        cache.get(1);               // key 1 moves to the frequency list; key 2 stays in recency
        cache.put(3, 3);            // key 2 is evicted into the recency ghost list
        assertEquals(-1, cache.get(2));
        double before = cache.targetRecencySize();
        cache.put(2, 2);            // ghost hit: a bigger recency list would have kept it

        assertTrue(cache.targetRecencySize() > before);
        assertEquals(2, cache.get(2));
    }

    @Test
    void updateReplacesValue() {
        ARCCache cache = new ARCCache(2);
        cache.put(1, 10);
        cache.put(1, 11);
        assertEquals(11, cache.get(1));
        assertEquals(1, cache.size());
    }

    @Test
    void zeroCapacityStoresNothing() {
        ARCCache cache = new ARCCache(0);
        cache.put(1, 10);
        assertEquals(-1, cache.get(1));
        assertEquals(0, cache.size());
    }
}
