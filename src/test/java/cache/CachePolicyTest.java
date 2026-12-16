package cache;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CachePolicyTest {

    @Test
    void createsTheMatchingCache() {
        assertInstanceOf(LRUCache.class, CachePolicy.LRU.create(3));
        assertInstanceOf(LFUCache.class, CachePolicy.LFU.create(3));
        assertInstanceOf(ARCCache.class, CachePolicy.ARC.create(3));
        assertEquals(3, CachePolicy.ARC.create(3).capacity());
    }

    @Test
    void parsesSettingsNamesIgnoringCaseAndSpaces() {
        assertEquals(CachePolicy.ARC, CachePolicy.fromId(" ARC "));
        assertEquals(CachePolicy.LRU, CachePolicy.fromId("lru"));
        assertThrows(IllegalArgumentException.class, () -> CachePolicy.fromId("fifo"));
    }
}
