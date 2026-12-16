package model;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import cache.Cache;
import cache.LFUCache;
import monitoring.SystemMonitor;

/**
 * A simulated server with its own cache. Passive: it starts no threads. Failure and recovery
 * are driven by the load balancer.
 */
public class Server {

    private final int serverId;
    private final AtomicInteger activeLoad;
    private final AtomicInteger processedRequests;
    private final AtomicInteger cacheHits;
    private final AtomicInteger cacheMisses;
    private final AtomicLong lastLatencyMillis;

    private final AtomicBoolean active = new AtomicBoolean(true);
    private volatile Cache cache;

    /** A server with an LFU cache of the given capacity. */
    public Server(int serverId, int cacheCapacity) {
        this(serverId, new LFUCache(cacheCapacity));
    }

    /** @param cache this server's cache; its policy decides what gets evicted */
    public Server(int serverId, Cache cache) {
        this.serverId = serverId;
        this.activeLoad = new AtomicInteger(0);
        this.processedRequests = new AtomicInteger(0);
        this.cacheHits = new AtomicInteger(0);
        this.cacheMisses = new AtomicInteger(0);
        this.lastLatencyMillis = new AtomicLong(0);
        this.cache = cache;
    }

    public int getServerId() {
        return serverId;
    }

    public int getCurrentLoad() {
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

    /** Swaps in a new (empty) cache, e.g. a different policy or size. Hit and miss counts are kept. */
    public void replaceCache(Cache newCache) {
        cache = newCache;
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

        Cache current = cache;   // one cache for the whole request, even if it is swapped meanwhile
        int value = current.get(requestId);

        if (value != -1) {
            cacheHits.incrementAndGet();
            SystemMonitor.logEvent("CACHE_HIT", "Server " + serverId + " served request " + requestId + " from cache");
            return true;
        }

        cacheMisses.incrementAndGet();
        SystemMonitor.logEvent("CACHE_MISS",
                "Server " + serverId + " processed request " + requestId + " after cache miss");

        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            // Keep the flag set so the worker loop sees it and exits.
            Thread.currentThread().interrupt();
        }

        int result = requestId * 10;
        current.put(requestId, result);

        return false;
    }

    @Override
    public String toString() {
        return "Server " + serverId
               + " | Active load: " + activeLoad.get()
               + " | Processed: " + processedRequests.get()
               + " | Active: " + active.get();
    }
}
