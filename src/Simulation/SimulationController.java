package Simulation;

import queue.RequestQueue;
import model.request;

import java.util.Random;

public class SimulationController {

    private RequestQueue queue;
    private Random rand;

    
    public SimulationController(RequestQueue queue) {
        this.queue = queue;
        this.rand = new Random();
    }

 
    public void startSimulation() {

        new Thread(() -> {

            while (true) {

                try {
                  
                    int id = rand.nextInt(20) + 1;

                    int priority = rand.nextInt(5) + 1;

                    request req = new request(id, priority);

                    queue.addRequest(req);

                    System.out.println("Generated Request -> ID: " + id + " Priority: " + priority);

                    Thread.sleep(100); 

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }

        }).start();
    }
}