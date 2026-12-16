package routing;

import java.util.*;

public class Dijkstra {

    static class Node implements Comparable<Node> {

        int node;
        int distance;

        public Node(int node, int distance) {
            this.node = node;
            this.distance = distance;
        }

        @Override
        public int compareTo(Node other) {
            return Integer.compare(this.distance, other.distance);
        }
    }

    public Map<Integer, Integer> shortestPath(Graph g, int source) {

        Map<Integer, Integer> distance = new HashMap<>();

        for(int node : g.getNodes()){
            distance.put(node, Integer.MAX_VALUE);
        }

        distance.put(source, 0);

        PriorityQueue<Node> pq = new PriorityQueue<>();
        pq.add(new Node(source,0));

        while(!pq.isEmpty()){

            Node current = pq.poll();
            int currentNode = current.node;
            int currentDistance = current.distance;

            // A shorter path to this node was already settled; this queue entry is stale.
            if (currentDistance > distance.get(currentNode)) {
                continue;
            }

            for(Graph.Edge edge : g.getNeighbors(currentNode)){

                int neighbor = edge.destination;
                int weight = edge.weight;

                int newDist = currentDistance + weight;

                if(newDist < distance.get(neighbor)){

                    distance.put(neighbor, newDist);
                    pq.add(new Node(neighbor,newDist));
                }
            }
        }

        return distance;
    }
}

