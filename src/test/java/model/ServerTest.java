package model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerTest {

    @Test
    void firstRequestMissesThenHits() {
        Server server = new Server(1, 2);

        assertFalse(server.processRequest(5));
        assertTrue(server.processRequest(5));
        assertEquals(2, server.getProcessedRequests());
        assertEquals(1, server.getServerCacheHits());
        assertEquals(1, server.getServerCacheMisses());
        assertEquals(1, server.getCacheOccupancy());
        assertEquals(2, server.getCacheCapacity());
    }

    @Test
    void replacingTheCacheStartsItEmpty() {
        Server server = new Server(1, 2);
        server.processRequest(5);
        server.replaceCache(new cache.ARCCache(7));

        assertEquals(0, server.getCacheOccupancy());
        assertEquals(7, server.getCacheCapacity());
        assertFalse(server.processRequest(5), "key 5 is gone with the old cache");
        assertEquals(2, server.getServerCacheMisses(), "counts carry on");
    }

    @Test
    void failAndRecoverReportWhetherStateChanged() {
        Server server = new Server(1, 2);

        assertTrue(server.isActive());
        assertTrue(server.fail());
        assertFalse(server.fail(), "already down");
        assertFalse(server.isActive());
        assertTrue(server.recover());
        assertFalse(server.recover(), "already up");
        assertTrue(server.isActive());
    }

    @Test
    void loadNeverGoesBelowZeroUnderContention() throws InterruptedException {
        Server server = new Server(1, 2);
        server.increaseLoad();

        Thread[] threads = new Thread[16];
        for (int i = 0; i < threads.length; i++) {
            threads[i] = new Thread(() -> {
                for (int k = 0; k < 10_000; k++) {
                    server.decreaseLoad();
                }
            });
            threads[i].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }

        assertEquals(0, server.getCurrentLoad());
    }

    @Test
    void createsNoBackgroundThreads() {
        int before = countThreads("server-recovery");
        for (int i = 0; i < 20; i++) {
            new Server(i, 2);
        }
        assertEquals(before, countThreads("server-recovery"));
    }

    private static int countThreads(String prefix) {
        return (int) Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().startsWith(prefix))
                .count();
    }
}
