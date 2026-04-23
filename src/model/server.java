package model;

import java.util.concurrent.atomic.AtomicInteger;
import Cache.LFUCache;
import Metrics.metrics;
public class server implements Comparable<server> {

    private int serverID;
    private AtomicInteger currentLoad;
  

    private int capacity = 2;
    private boolean isActive = true;
    private LFUCache cache;

    public server(int serverID) {

        this.serverID = serverID;
        this.currentLoad = new AtomicInteger(0);
        this.isActive = true;
        autoRecover();
        cache = new LFUCache(capacity);
    }

    public int getserverID() {
        return serverID;
    }
    public void autoRecover() {
        new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(5000); 

                    if (!isActive) {
                        isActive = true;
                        System.out.println(" Server " + serverID + " RECOVERED!");
                    }

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }).start();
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
    public void failServer() {
        isActive = false;
    }

    public void recoverServer() {
        isActive = true;
    }

    

    public String processRequest(int requestId) {

        long start = System.currentTimeMillis();
         
        metrics.recordRequest(); // total request

        int value = cache.get(requestId);

        if (value != -1) {
            metrics.recordCacheHit();

            long end = System.currentTimeMillis();
            metrics.recordLatency(end - start);

            return "CACHE HIT for request " + requestId + " on Server " + serverID;
        }

      
        metrics.recordCacheMiss();

        try {
            Thread.sleep(100);
        } catch (Exception e) {}

        int result = requestId * 10;

        cache.put(requestId, result);

        long end = System.currentTimeMillis();
        metrics.recordLatency(end - start);

        return " CACHE MISS → processed request " + requestId + " on Server " + serverID;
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