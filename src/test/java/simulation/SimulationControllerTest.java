package simulation;

import config.SimulationConfig;
import metrics.Metrics;
import model.Request;
import org.junit.jupiter.api.Test;
import queue.RequestQueue;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationControllerTest {

    @Test
    void generatesRequestsOnlyFromClientNodesAndWithinTheKeyRange() throws InterruptedException {
        RequestQueue queue = new RequestQueue(1000);
        SimulationController generator = new SimulationController(queue, new Metrics(), List.of(0, 1, 3), 5, 25);

        generator.startSimulation();
        Thread.sleep(600);
        generator.pauseSimulation();

        Set<Integer> origins = new TreeSet<>();
        Set<Integer> keys = new TreeSet<>();
        Request request;
        while ((request = queue.getNextRequest()) != null) {
            origins.add(request.getOriginNode());
            keys.add(request.getRequestId());
            assertTrue(request.getPriority() >= 1 && request.getPriority() <= 5);
        }
        assertFalse(origins.isEmpty(), "generator produced nothing");
        assertTrue(Set.of(0, 1, 3).containsAll(origins), "origins " + origins);
        assertTrue(keys.stream().allMatch(k -> k >= 1 && k <= 5), "keys " + keys);
    }

    @Test
    void countsRequestsRejectedByAFullQueue() throws InterruptedException {
        RequestQueue queue = new RequestQueue(1);
        Metrics metrics = new Metrics();
        SimulationController generator = new SimulationController(queue, metrics, List.of(0), 5, 25);

        generator.startSimulation();
        Thread.sleep(300);
        generator.pauseSimulation();

        assertEquals(1, queue.size());
        assertTrue(metrics.snapshot().getRejectedRequests() > 0);
    }

    @Test
    void rateIsClampedToTheSupportedRange() {
        SimulationController generator =
                new SimulationController(new RequestQueue(10), new Metrics(), List.of(0), 5, 10);

        generator.setRequestsPerSecond(1000);
        assertEquals(SimulationConfig.MAX_RATE, generator.getRequestsPerSecond());
        generator.setRequestsPerSecond(-3);
        assertEquals(SimulationConfig.MIN_RATE, generator.getRequestsPerSecond());
    }

    @Test
    void togglePausesAndResumes() {
        SimulationController generator =
                new SimulationController(new RequestQueue(10), new Metrics(), List.of(0), 5, 10);

        assertFalse(generator.isPaused());
        generator.toggleSimulation();
        assertTrue(generator.isPaused());
        generator.toggleSimulation();
        assertFalse(generator.isPaused());
    }

    @Test
    void needsAtLeastOneClientNode() {
        assertThrows(IllegalArgumentException.class,
                () -> new SimulationController(new RequestQueue(10), new Metrics(), List.of(), 5, 10));
    }
}
