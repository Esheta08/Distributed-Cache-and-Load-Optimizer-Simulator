package queue;

import model.request;
import java.util.concurrent.PriorityBlockingQueue;

public class RequestQueue {

    public static final int DEFAULT_CAPACITY = 100;

    private final PriorityBlockingQueue<request> queue;
    private final int capacity;

    public RequestQueue() {
        this(DEFAULT_CAPACITY);
    }

    public RequestQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
        this.queue = new PriorityBlockingQueue<>();
    }

    /**
     * Adds a request if there is room.
     *
     * @return true if queued, false if the queue is full and the request was rejected
     */
    public synchronized boolean addRequest(request req) {
        // Producers are serialized by this lock and consumers only ever shrink the queue,
        // so the size check cannot be raced past the capacity.
        if (queue.size() >= capacity) {
            return false;
        }
        queue.add(req);
        return true;
    }

    /** Blocks until a request is available. */
    public request takeNextRequest() throws InterruptedException {
        return queue.take();
    }

    /** Returns the next request, or null if the queue is empty. */
    public request getNextRequest() {
        return queue.poll();
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public int size() {
        return queue.size();
    }

    public int capacity() {
        return capacity;
    }
}
