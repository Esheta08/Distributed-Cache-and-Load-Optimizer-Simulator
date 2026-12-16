Distributed Cache and Load Optimizer Simulator

Overview  
A Java-based simulation of a distributed system designed to demonstrate intelligent load balancing, caching strategies, and network-aware request routing.

Features  
- Load balancing using a latency and load-based scoring function  
- Hybrid caching mechanism combining LRU and LFU policies  
- Shortest-path routing using Dijkstra's algorithm  
- Multithreaded request processing for concurrent simulation  
- Fault tolerance with retry and failure handling mechanisms  

Architecture  
- Distributed servers modeled as a graph using an adjacency list representation  
- Load balancer dynamically assigns incoming requests to optimal servers  
- Integrated cache layer to reduce response time and improve efficiency  

Metrics  
- Latency measurement for request handling  
- Cache hit ratio tracking  
- Throughput analysis under varying loads  

Tech Stack  
Java, Multithreading, Data Structures, Graph Algorithms, Java Swing 

Build and run  
Requires JDK 19 or newer. Maven itself is not needed: the included wrapper (`mvnw`, or `mvnw.cmd` on Windows) downloads it on first use.

```bash
./mvnw verify                 # compile and run the tests
./mvnw exec:java              # start the simulator and dashboard
java -jar target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar   # or run the packaged jar
```

Configuration  
Default settings live in `src/main/resources/simulator.properties`: the network links, which nodes host servers, cache size and eviction policy (`lru`, `lfu`, or `arc`), balancing strategy (`latency-aware`, `least-connections`, `round-robin`, or `consistent-hash`), load weight, failure rate, recovery time, queue size, worker threads, generator rate, key count, key popularity skew (Zipf exponent), an optional seed that makes runs repeatable, and failure detection (health-check interval, and the circuit breaker's failure threshold and open time).

Dashboard controls  
The Control Deck pauses traffic, sets the request rate, and switches the balancing strategy, cache policy and cache size while the simulation runs (switching resets the metrics so the new numbers stand alone). Each server card has a Kill/Recover button: the balancer is not told about a kill, so you can watch it notice through failed requests and health checks, open the server's circuit breaker, and close it again after recovery. To change any of them, write a file with just those keys and pass it as the first argument:

```bash
printf 'servers.cacheCapacity = 8\nworkers.threads = 4\n' > my.properties
java -jar target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar my.properties
./mvnw exec:java -Dexec.args=my.properties
```

Benchmark  
Runs every cache policy with every balancing strategy on the same seeded traffic, all at once, then prints a comparison table and writes `benchmark-results.csv`:

```bash
java -cp target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar app.Benchmark                # 60 s, default settings
java -cp target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar app.Benchmark my.properties --seconds 30 --csv results.csv
./mvnw exec:java -Dmain.class=app.Benchmark -Dexec.args="--seconds 30"
```
