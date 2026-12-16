package cache;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LFUCacheTest {

    @Test
    void missReturnsMinusOne() {
        LFUCache cache = new LFUCache(2);
        assertEquals(-1, cache.get(1));
    }

    @Test
    void returnsStoredValue() {
        LFUCache cache = new LFUCache(2);
        cache.put(1, 10);
        assertEquals(10, cache.get(1));
    }

    @Test
    void evictsLeastFrequentlyUsedKey() {
        LFUCache cache = new LFUCache(2);
        cache.put(1, 10);
        cache.put(2, 20);
        cache.get(1);            // key 1 used twice, key 2 once
        cache.put(3, 30);        // evicts key 2

        assertEquals(10, cache.get(1));
        assertEquals(-1, cache.get(2));
        assertEquals(30, cache.get(3));
    }

    @Test
    void breaksFrequencyTiesByLeastRecentlyUsed() {
        LFUCache cache = new LFUCache(2);
        cache.put(1, 10);
        cache.put(2, 20);        // both at frequency 1; key 1 is older
        cache.put(3, 30);        // evicts key 1

        assertEquals(-1, cache.get(1));
        assertEquals(20, cache.get(2));
        assertEquals(30, cache.get(3));
    }

    @Test
    void updatingAKeyKeepsItAndCountsAsAUse() {
        LFUCache cache = new LFUCache(2);
        cache.put(1, 10);
        cache.put(2, 20);
        cache.put(1, 11);        // key 1 now frequency 2
        cache.put(3, 30);        // evicts key 2

        assertEquals(11, cache.get(1));
        assertEquals(-1, cache.get(2));
        assertEquals(2, cache.size());
    }

    @Test
    void neverExceedsCapacity() {
        LFUCache cache = new LFUCache(3);
        for (int key = 0; key < 50; key++) {
            cache.put(key, key);
        }
        assertEquals(3, cache.size());
        assertEquals(3, cache.capacity());
    }

    @Test
    void zeroCapacityStoresNothing() {
        LFUCache cache = new LFUCache(0);
        cache.put(1, 10);
        assertEquals(-1, cache.get(1));
        assertEquals(0, cache.size());
    }
}
