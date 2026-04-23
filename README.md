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


