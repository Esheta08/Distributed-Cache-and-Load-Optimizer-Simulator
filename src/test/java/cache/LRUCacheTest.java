package cache;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LRUCacheTest {

    @Test
    void missReturnsMinusOne() {
        assertEquals(-1, new LRUCache(2).get(1));
    }

    @Test
    void evictsLeastRecentlyUsedKey() {
        LRUCache cache = new LRUCache(2);
        cache.put(1, 10);
        cache.put(2, 20);
        cache.put(3, 30);        // evicts key 1, the oldest

        assertEquals(-1, cache.get(1));
        assertEquals(20, cache.get(2));
        assertEquals(30, cache.get(3));
    }

    @Test
    void readingAKeyMakesItMostRecent() {
        LRUCache cache = new LRUCache(2);
        cache.put(1, 10);
        cache.put(2, 20);
        cache.get(1);            // key 2 is now least recent
        cache.put(3, 30);        // evicts key 2

        assertEquals(10, cache.get(1));
        assertEquals(-1, cache.get(2));
    }

    @Test
    void updatingAKeyReplacesValueAndRefreshesIt() {
        LRUCache cache = new LRUCache(2);
        cache.put(1, 10);
        cache.put(2, 20);
        cache.put(1, 11);        // key 2 is now least recent
        cache.put(3, 30);        // evicts key 2

        assertEquals(11, cache.get(1));
        assertEquals(-1, cache.get(2));
    }

    @Test
    void zeroCapacityStoresNothing() {
        LRUCache cache = new LRUCache(0);
        cache.put(1, 10);
        assertEquals(-1, cache.get(1));
    }
}
