package routing;

import config.SimulationConfig;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DijkstraTest {

    @Test
    void matchesFloydWarshallOnTheDefaultNetwork() {
        SimulationConfig config = SimulationConfig.defaults();
        Graph graph = new Graph();
        config.nodes().forEach(graph::addNode);
        config.links().forEach(l -> graph.addConnection(l.from(), l.to(), l.latencyMillis()));

        int n = config.nodes().size();
        long inf = Long.MAX_VALUE / 4;
        long[][] expected = new long[n][n];
        for (long[] row : expected) {
            Arrays.fill(row, inf);
        }
        for (int i = 0; i < n; i++) {
            expected[i][i] = 0;
        }
        for (SimulationConfig.Link l : config.links()) {
            expected[l.from()][l.to()] = Math.min(expected[l.from()][l.to()], l.latencyMillis());
            expected[l.to()][l.from()] = Math.min(expected[l.to()][l.from()], l.latencyMillis());
        }
        for (int k = 0; k < n; k++) {
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    expected[i][j] = Math.min(expected[i][j], expected[i][k] + expected[k][j]);
                }
            }
        }

        Dijkstra dijkstra = new Dijkstra();
        for (int source = 0; source < n; source++) {
            Map<Integer, Integer> actual = dijkstra.shortestPath(graph, source);
            for (int target = 0; target < n; target++) {
                assertEquals(expected[source][target], (long) actual.get(target),
                        "distance " + source + " -> " + target);
            }
        }
    }

    @Test
    void prefersALongerChainOfShortLinks() {
        Graph graph = new Graph();
        for (int i = 0; i < 4; i++) {
            graph.addNode(i);
        }
        graph.addConnection(0, 3, 10);
        graph.addConnection(0, 1, 1);
        graph.addConnection(1, 2, 1);
        graph.addConnection(2, 3, 1);

        assertEquals(3, new Dijkstra().shortestPath(graph, 0).get(3));
    }

    @Test
    void unreachableNodesStayAtMaxValue() {
        Graph graph = new Graph();
        graph.addNode(0);
        graph.addNode(1);
        graph.addNode(2);
        graph.addConnection(0, 1, 5);

        Map<Integer, Integer> distances = new Dijkstra().shortestPath(graph, 0);
        assertEquals(0, distances.get(0));
        assertEquals(5, distances.get(1));
        assertEquals(Integer.MAX_VALUE, distances.get(2));
    }
}
