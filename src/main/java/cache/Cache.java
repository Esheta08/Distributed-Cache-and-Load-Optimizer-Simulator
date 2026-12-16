package cache;

/**
 * A fixed-capacity, thread-safe key/value cache with an eviction policy.
 * Values must be non-negative: {@link #get} uses -1 to report a miss.
 */
public interface Cache {

    /** @return the cached value, or -1 on a miss. A hit counts as a use for the eviction policy. */
    int get(int key);

    /** Stores or updates a value, evicting according to the policy when full. */
    void put(int key, int value);

    /** Entries currently cached. */
    int size();

    /** Most entries the cache will hold. */
    int capacity();
}
