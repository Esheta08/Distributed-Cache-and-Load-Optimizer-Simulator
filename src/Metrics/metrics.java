package Metrics;

public class metrics {

    private static int totalRequests = 0;
    private static int cacheHits = 0;
    private static int cacheMisses = 0;
    private static long totalLatency = 0;

 
    public static synchronized void recordRequest() {
        totalRequests++;
    }


    public static synchronized void recordCacheHit() {
        cacheHits++;
    }


    public static synchronized void recordCacheMiss() {
        cacheMisses++;
    }

  
    public static synchronized void recordLatency(long latency) {
        totalLatency += latency;
    }
    public static int getTotalRequests() {
        return totalRequests;
    }

    public static int getCacheHits() {
        return cacheHits;
    }

    public static int getCacheMisses() {
        return cacheMisses;
    }
  
    public static synchronized void printStats() {

        System.out.println("\n ===== SYSTEM METRICS =====");

        System.out.println("Total Requests: " + totalRequests);
        System.out.println("Cache Hits: " + cacheHits);
        System.out.println("Cache Misses: " + cacheMisses);

        double hitRatio = (totalRequests == 0) ? 0 :
                (cacheHits * 100.0) / totalRequests;

        System.out.println("Cache Hit Ratio: " + hitRatio + "%");

        double avgLatency = (totalRequests == 0) ? 0 :
                (totalLatency * 1.0) / totalRequests;

        System.out.println("Average Latency: " + avgLatency + " ms");

        System.out.println("============================\n");
    }
}