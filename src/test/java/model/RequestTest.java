package model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestTest {

    @Test
    void lowerPriorityNumberComesFirst() {
        assertTrue(new Request(1, 1, 0).compareTo(new Request(2, 3, 0)) < 0);
    }

    @Test
    void equalPriorityKeepsArrivalOrder() {
        PriorityQueue<Request> queue = new PriorityQueue<>();
        queue.add(new Request(101, 2, 0));
        queue.add(new Request(102, 2, 0));
        queue.add(new Request(103, 1, 0));
        queue.add(new Request(104, 2, 0));

        List<Integer> order = new ArrayList<>();
        while (!queue.isEmpty()) {
            order.add(queue.poll().getRequestId());
        }
        assertEquals(List.of(103, 101, 102, 104), order);
    }

    @Test
    void keepsOriginAndCreationTime() {
        Request request = new Request(7, 2, 3, 12345L);
        assertEquals(7, request.getRequestId());
        assertEquals(2, request.getPriority());
        assertEquals(3, request.getOriginNode());
        assertEquals(12345L, request.getCreatedAtNanos());
    }
}
