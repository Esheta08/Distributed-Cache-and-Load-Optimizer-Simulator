package model;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import Cache.LFUCache;
import monitoring.SystemMonitor;

/**
 * A simulated server with its own cache. Passive: it starts no threads. Failure and recovery
 * are driven by the load balancer.
 */
public class server {

    private final int serverID;
    private final AtomicInteger activeLoad;
    private final AtomicInteger processedRequests;
    private final AtomicInteger cacheHits;
    private final AtomicInteger cacheMisses;
    private final AtomicLong lastLatencyMillis;

    private final int capacity = 2;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final LFUCache cache;

    public server(int serverID) {
        this.serverID = serverID;
        this.activeLoad = new AtomicInteger(0);
        this.processedRequests = new AtomicInteger(0);
        this.cacheHits = new AtomicInteger(0);
        this.cacheMisses = new AtomicInteger(0);
        this.lastLatencyMillis = new AtomicLong(0);
        this.cache = new LFUCache(capacity);
    }

    public int getserverID() {
        return serverID;
    }

    public int getcurrentLoad() {
        return activeLoad.get();
    }

    public int getProcessedRequests() {
        return processedRequests.get();
    }

    public int getServerCacheHits() {
        return cacheHits.get();
    }

    public int getServerCacheMisses() {
        return cacheMisses.get();
    }

    public long getLastLatencyMillis() {
        return lastLatencyMillis.get();
    }

    public int getCacheOccupancy() {
        return cache.size();
    }

    public int getCacheCapacity() {
        return cache.capacity();
    }

    public boolean isActive() {
        return active.get();
    }

    public void increaseLoad() {
        activeLoad.incrementAndGet();
    }

    public void decreaseLoad() {
        // Atomic floor at zero; a separate check-then-decrement could race below zero.
        activeLoad.updateAndGet(load -> Math.max(0, load - 1));
    }

    /** Marks the server down. @return true if it was up (this call took it down). */
    public boolean fail() {
        return active.compareAndSet(true, false);
    }

    /** Marks the server up. @return true if it was down. */
    public boolean recover() {
        return active.compareAndSet(false, true);
    }

    /** Records the end-to-end latency of the latest request this server completed. */
    public void recordLatency(long latencyMillis) {
        lastLatencyMillis.set(latencyMillis);
    }

    /**
     * Serves a request from cache, or does the (simulated) work on a miss and caches the result.
     *
     * @return true on a cache hit, false on a miss
     */
    public boolean processRequest(int requestId) {

        processedRequests.incrementAndGet();

        int value = cache.get(requestId);

        if (value != -1) {
            cacheHits.incrementAndGet();
            SystemMonitor.logEvent("CACHE_HIT", "Server " + serverID + " served request " + requestId + " from cache");
            return true;
        }

        cacheMisses.incrementAndGet();
        SystemMonitor.logEvent("CACHE_MISS",
                "Server " + serverID + " processed request " + requestId + " after cache miss");

        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            // Keep the flag set so the worker loop sees it and exits.
            Thread.currentThread().interrupt();
        }

        int result = requestId * 10;
        cache.put(requestId, result);

        return false;
    }

    @Override
    public String toString() {
        return "Server " + serverID
               + " | Active load: " + activeLoad.get()
               + " | Processed: " + processedRequests.get()
               + " | Active: " + active.get();
    }
}
































/*package model;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class server implements Comparable<server> {

    private int serverID;
    private AtomicInteger currentLoad;
    private boolean isActive;

    private int capacity = 5;

    // cache structures
    private LinkedHashMap<Integer, Integer> cache;
    private HashMap<Integer, Integer> frequency;

    public server(int serverID) {

        this.serverID = serverID;
        this.currentLoad = new AtomicInteger(0);
        this.isActive = true;

        cache = new LinkedHashMap<>(capacity, 0.75f, true);
        frequency = new HashMap<>();
    }

    public int getserverID() {
        return serverID;
    }

    public int getcurrentLoad() {
        return currentLoad.get();
    }

    public boolean isActive() {
        return isActive;
    }

    public void increaseLoad() {
        currentLoad.incrementAndGet();
    }

    public void decreaseLoad() {
        if (currentLoad.get() > 0)
            currentLoad.decrementAndGet();
    }

    public void fail() {
        isActive = false;
    }

    public void recover() {
        isActive = true;
    }

    // 🔥 CRITICAL: synchronized method
    public synchronized void processRequest(int requestID) {

        if (cache.containsKey(requestID)) {

            System.out.println("Server " + serverID + " Cache HIT for request " + requestID);

            frequency.put(requestID, frequency.get(requestID) + 1);

            cache.get(requestID); // refresh LRU

        } else {

            System.out.println("Server " + serverID + " Cache MISS for request " + requestID);

            int result = requestID * 100;

            if (cache.size() >= capacity) {

                int removeKey = -1;
                int minFreq = Integer.MAX_VALUE;

                for (Map.Entry<Integer, Integer> entry : cache.entrySet()) {

                    int key = entry.getKey();
                    int freq = frequency.get(key);

                    if (freq < minFreq) {
                        minFreq = freq;
                        removeKey = key;
                    }
                }

                if (removeKey != -1) {
                    cache.remove(removeKey);
                    frequency.remove(removeKey);
                    System.out.println("Evicted key " + removeKey);
                }
            }

            cache.put(requestID, result);
            frequency.put(requestID, 1);
        }
    }

    @Override
    public int compareTo(server other) {
        return Integer.compare(this.getcurrentLoad(), other.getcurrentLoad());
    }

    @Override
    public String toString() {
        return "Server " + serverID + 
               " | Requests processed: " + currentLoad.get() + 
               " | Active: " + isActive;
    }
}*/