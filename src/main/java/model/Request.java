package model;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A simulated client request. Lower priority numbers are served first (1 = most urgent);
 * requests with equal priority are served in arrival order. The origin node is the network
 * location the request enters from, independent of which key it asks for.
 */
public class Request implements Comparable<Request> {

    private static final AtomicLong SEQUENCE = new AtomicLong();

    private final int requestId;
    private final int priority;
    private final int originNode;
    private final long sequence;
    private final long createdAtNanos;

    public Request(int requestId, int priority, int originNode) {
        this(requestId, priority, originNode, System.nanoTime());
    }

    /** @param createdAtNanos creation time on the same clock the metrics use. */
    public Request(int requestId, int priority, int originNode, long createdAtNanos) {
        this.requestId = requestId;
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

    public int getRequestId() {
        return requestId;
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
    public int compareTo(Request other) {
        int byPriority = Integer.compare(this.priority, other.priority);
        if (byPriority != 0) {
            return byPriority;
        }
        // FIFO tie-break so equal-priority requests keep their arrival order.
        return Long.compare(this.sequence, other.sequence);
    }

    @Override
    public String toString() {
        return "Request " + requestId + " [Priority: " + priority + ", from node " + originNode + "]";
    }
}
