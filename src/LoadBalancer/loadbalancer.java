package LoadBalancer;

import model.server;
import model.request;
import Routing.graph;
import Routing.dijikstra;
import queue.RequestQueue;

import java.util.*;

public class loadbalancer {

    private PriorityQueue<server> serverQueue;
    private List<server> serverList;

    private graph network;
    private dijikstra router;

    private RequestQueue requestQueue;

 
    public loadbalancer(graph network, RequestQueue queue) {

        serverQueue = new PriorityQueue<>();
        serverList = new ArrayList<>();

        this.network = network;
        this.requestQueue = queue;

        router = new dijikstra();
    }

    public synchronized void addServer(server server) {
        serverQueue.add(server);
        serverList.add(server);
    }

    public void handleRequest(request req) {

        server chosenServer = null;

      
        synchronized (this) {

            if (serverList.isEmpty()) {
                System.out.println("No servers available!");
                return;
            }

            int source = req.getRequestID() % network.getSize(); // dynamic source

            Map<Integer, Integer> distances = router.shortestPath(network, source);

            int bestScore = Integer.MAX_VALUE;

            for (server s : serverList) {

                if (!s.isActive()) continue;

                int serverID = s.getserverID();

                int latency = distances.getOrDefault(serverID, Integer.MAX_VALUE);
                int load = s.getcurrentLoad();

                int score = latency + (load * 5);

                if (score < bestScore) {
                    bestScore = score;
                    chosenServer = s;
                }
            }
        }

       
        if (chosenServer == null) {

            System.out.println("⚠ No active server, retrying request: " + req);

            if (req.getRetryCount() < 3) {
                req.incrementRetry();

                try {
                    Thread.sleep(200); 
                } catch (Exception e) {}

                requestQueue.addRequest(req);
            } else {
                System.out.println("❌ Dropping request after max retries: " + req);
            }

            return;
        }

   
        System.out.println(req + " routed to Server " + chosenServer.getserverID());

        chosenServer.increaseLoad();


        String result = chosenServer.processRequest(req.getRequestID());

        System.out.println(result);

       
        if (Math.random() < 0.01) { 
            chosenServer.failServer();
            System.out.println("🚨 Server " + chosenServer.getserverID() + " FAILED!");
        }

    
        synchronized (this) {
            serverQueue.remove(chosenServer);
            serverQueue.add(chosenServer);
        }
    }

    public synchronized void displayServers() {

        System.out.println("\nServer Status:");

        for (server s : serverQueue) {
            System.out.println(s);
        }
    }
}