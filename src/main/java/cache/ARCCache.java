package cache;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;

/**
 * Adaptive Replacement Cache (Megiddo and Modha, FAST 2003): a hybrid of recency and frequency.
 *
 * <ul>
 *   <li>T1 holds keys seen once recently (recency), T2 keys seen at least twice (frequency).</li>
 *   <li>B1 and B2 are "ghost" lists remembering keys recently evicted from T1 and T2, without
 *       their values.</li>
 *   <li>A miss on a key in B1 means T1 was too small, so the target size {@code p} of T1 grows;
 *       a miss on a key in B2 shrinks it. The cache keeps tuning itself between LRU-like and
 *       LFU-like behaviour to whatever the workload rewards.</li>
 * </ul>
 *
 * Every list is kept in LRU order: first entry = least recent, last entry = most recent.
 * {@link #get} only changes state on a hit; the adaptation for a miss happens in {@link #put},
 * which is when a missed key is actually brought into the cache.
 */
public class ARCCache implements Cache {

    private final int capacity;

    private final LinkedHashMap<Integer, Integer> t1 = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, Integer> t2 = new LinkedHashMap<>();
    private final LinkedHashSet<Integer> b1 = new LinkedHashSet<>();
    private final LinkedHashSet<Integer> b2 = new LinkedHashSet<>();

    /** Target size for T1. Fractional so small ghost-list ratios still move it. */
    private double p;

    public ARCCache(int capacity) {
        if (capacity < 0) {
            throw new IllegalArgumentException("capacity must be >= 0");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized int get(int key) {
        Integer value = t1.remove(key);
        if (value == null) {
            value = t2.remove(key);
        }
        if (value == null) {
            return -1;
        }
        t2.put(key, value);          // seen again: most recent end of the frequency list
        return value;
    }

    @Override
    public synchronized void put(int key, int value) {
        if (capacity == 0) {
            return;
        }

        // Already cached: update and treat as a use.
        if (t1.containsKey(key) || t2.containsKey(key)) {
            t1.remove(key);
            t2.remove(key);
            t2.put(key, value);
            return;
        }

        // Ghost hit in B1: recency would have kept it, so favour T1.
        if (b1.contains(key)) {
            double delta = Math.max(1.0, (double) b2.size() / b1.size());
            p = Math.min(capacity, p + delta);
            replace(false);
            b1.remove(key);
            t2.put(key, value);
            return;
        }

        // Ghost hit in B2: frequency would have kept it, so favour T2.
        if (b2.contains(key)) {
            double delta = Math.max(1.0, (double) b1.size() / b2.size());
            p = Math.max(0, p - delta);
            replace(true);
            b2.remove(key);
            t2.put(key, value);
            return;
        }

        // Brand-new key.
        int l1 = t1.size() + b1.size();
        int total = l1 + t2.size() + b2.size();
        if (l1 == capacity) {
            if (t1.size() < capacity) {
                removeOldest(b1);
                replace(false);
            } else {
                removeOldest(t1);    // B1 is empty: drop T1's least recent entry outright
            }
        } else if (total >= capacity) {
            if (total == 2 * capacity) {
                removeOldest(b2);
            }
            replace(false);
        }
        t1.put(key, value);
    }

    /**
     * Frees one cache slot by moving the least recent entry of T1 or T2 into its ghost list.
     *
     * @param requestInB2 whether the key being inserted came from B2 (tips the choice to T1 at the target)
     */
    private void replace(boolean requestInB2) {
        if (!t1.isEmpty() && (t1.size() > p || (requestInB2 && t1.size() == (int) Math.round(p)))) {
            b1.add(removeOldest(t1));
        } else if (!t2.isEmpty()) {
            b2.add(removeOldest(t2));
        } else if (!t1.isEmpty()) {
            b1.add(removeOldest(t1));
        }
    }

    private static Integer removeOldest(LinkedHashMap<Integer, Integer> list) {
        Iterator<Integer> it = list.keySet().iterator();
        Integer key = it.next();
        it.remove();
        return key;
    }

    private static void removeOldest(LinkedHashSet<Integer> list) {
        Iterator<Integer> it = list.iterator();
        if (it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    @Override
    public synchronized int size() {
        return t1.size() + t2.size();
    }

    @Override
    public int capacity() {
        return capacity;
    }

    /** Current target size of the recency list T1 (for tests and diagnostics). */
    synchronized double targetRecencySize() {
        return p;
    }

    /** Ghost entries remembered (for tests): never more than the capacity on each side combined. */
    synchronized int ghostSize() {
        return b1.size() + b2.size();
    }
}
