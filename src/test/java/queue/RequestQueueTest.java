package queue;

import model.Request;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestQueueTest {

    @Test
    void rejectsRequestsOnceFull() {
        RequestQueue queue = new RequestQueue(3);
        int accepted = 0;
        for (int i = 0; i < 5; i++) {
            if (queue.addRequest(new Request(i, 1, 0))) {
                accepted++;
            }
        }
        assertEquals(3, accepted);
        assertEquals(3, queue.size());
        assertFalse(queue.addRequest(new Request(99, 1, 0)));
    }

    @Test
    void servesHighestPriorityThenOldest() {
        RequestQueue queue = new RequestQueue(10);
        queue.addRequest(new Request(1, 3, 0));
        queue.addRequest(new Request(2, 1, 0));
        queue.addRequest(new Request(3, 1, 0));

        assertEquals(2, queue.getNextRequest().getRequestId());
        assertEquals(3, queue.getNextRequest().getRequestId());
        assertEquals(1, queue.getNextRequest().getRequestId());
        assertNull(queue.getNextRequest());
        assertTrue(queue.isEmpty());
    }

    @Test
    void idleTakerBlocksAndWakesWhenWorkArrives() throws Exception {
        RequestQueue queue = new RequestQueue(10);
        Request[] taken = new Request[1];
        Thread worker = new Thread(() -> {
            try {
                taken[0] = queue.takeNextRequest();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        worker.start();

        waitForState(worker, Thread.State.WAITING);
        queue.addRequest(new Request(42, 1, 0));
        worker.join(TimeUnit.SECONDS.toMillis(2));

        assertFalse(worker.isAlive());
        assertEquals(42, taken[0].getRequestId());
    }

    @Test
    void blockedTakerExitsOnInterrupt() throws Exception {
        RequestQueue queue = new RequestQueue(10);
        Thread worker = new Thread(() -> {
            try {
                queue.takeNextRequest();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        worker.start();

        waitForState(worker, Thread.State.WAITING);
        worker.interrupt();
        worker.join(TimeUnit.SECONDS.toMillis(2));

        assertFalse(worker.isAlive());
    }

    @Test
    void capacityMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> new RequestQueue(0));
    }

    private static void waitForState(Thread thread, Thread.State state) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (thread.getState() != state && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(state, thread.getState());
    }
}
