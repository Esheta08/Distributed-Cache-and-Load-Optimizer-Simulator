package cache;

import java.util.Locale;
import java.util.function.IntFunction;

/** The eviction policies a server cache can use, by their settings-file name. */
public enum CachePolicy {

    LRU("lru", "LRU (least recently used)", LRUCache::new),
    LFU("lfu", "LFU (least frequently used)", LFUCache::new),
    ARC("arc", "ARC (adaptive recency/frequency hybrid)", ARCCache::new);

    private final String id;
    private final String description;
    private final IntFunction<Cache> factory;

    CachePolicy(String id, String description, IntFunction<Cache> factory) {
        this.id = id;
        this.description = description;
        this.factory = factory;
    }

    /** Name used in settings files and reports, e.g. {@code lfu}. */
    public String id() {
        return id;
    }

    public String description() {
        return description;
    }

    public Cache create(int capacity) {
        return factory.apply(capacity);
    }

    public static CachePolicy fromId(String id) {
        String wanted = id.trim().toLowerCase(Locale.ROOT);
        for (CachePolicy policy : values()) {
            if (policy.id.equals(wanted)) {
                return policy;
            }
        }
        throw new IllegalArgumentException("unknown cache policy \"" + id + "\" (expected lru, lfu or arc)");
    }
}
