package model;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A simulated client request. Lower priority numbers are served first (1 = most urgent);
 * requests with equal priority are served in arrival order.
 */
public class request implements Comparable<request> {

    private static final AtomicLong SEQUENCE = new AtomicLong();

    private final int requestID;
    private final int priority;
    private final long sequence;

    public request(int requestID, int priority) {
        this.requestID = requestID;
        this.priority = priority;
        this.sequence = SEQUENCE.getAndIncrement();
    }

    public long getSequence() {
        return sequence;
    }

    public int getRequestID() {
        return requestID;
    }

    public int getPriority() {
        return priority;
    }
 
    private int retryCount = 0;

    public int getRetryCount() {
        return retryCount;
    }

    public void incrementRetry() {
        retryCount++;
    }
    @Override
    public int compareTo(request other) {
        int byPriority = Integer.compare(this.priority, other.priority);
        if (byPriority != 0) {
            return byPriority;
        }
        // FIFO tie-break so equal-priority requests keep their arrival order.
        return Long.compare(this.sequence, other.sequence);
    }

    @Override
    public String toString() {
        return "Request " + requestID + " [Priority: " + priority + "]";
    }
}
