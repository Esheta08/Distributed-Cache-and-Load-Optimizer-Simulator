package model;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A simulated client request. Lower priority numbers are served first (1 = most urgent);
 * requests with equal priority are served in arrival order. The origin node is the network
 * location the request enters from, independent of which key it asks for.
 */
public class request implements Comparable<request> {

    private static final AtomicLong SEQUENCE = new AtomicLong();

    private final int requestID;
    private final int priority;
    private final int originNode;
    private final long sequence;
    private final long createdAtNanos;

    public request(int requestID, int priority, int originNode) {
        this(requestID, priority, originNode, System.nanoTime());
    }

    /** @param createdAtNanos creation time on the same clock the metrics use. */
    public request(int requestID, int priority, int originNode, long createdAtNanos) {
        this.requestID = requestID;
        this.priority = priority;
        this.originNode = originNode;
        this.sequence = SEQUENCE.getAndIncrement();
        this.createdAtNanos = createdAtNanos;
    }

    public int getOriginNode() {
        return originNode;
    }

    public long getCreatedAtNanos() {
        return createdAtNanos;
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
        return "Request " + requestID + " [Priority: " + priority + ", from node " + originNode + "]";
    }
}
