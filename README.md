# Distributed Cache and Load Optimizer Simulator

A Java simulation of a small distributed cache: client requests enter a weighted network, a load balancer routes each one to a cache server, and every stage is measured. Cache eviction policies and balancing strategies can be swapped, live or in a side-by-side benchmark. Servers crash, and the balancer has to discover that on its own through health checks and circuit breakers.

![Live dashboard](docs/dashboard.png)

## Highlights

- **Four balancing strategies:** latency-aware scoring, least-connections, round-robin, and consistent hashing on a hash ring with virtual nodes.
- **Three cache policies:** LRU, LFU, and ARC (Adaptive Replacement Cache), a hybrid that tunes itself between recency and frequency.
- **Network-aware routing:** all-pairs shortest paths (Dijkstra) are computed once at startup, and each request pays its real network distance.
- **Failure detection, not failure knowledge:** the balancer is never told a server died. Health checks and failed requests open a per-server circuit breaker.
- **Honest metrics:** end-to-end latency split into queue, network and processing time; p50/p95/p99; throughput from timestamps; drops, retries and failed attempts counted separately.
- **Reproducible benchmark:** all 12 policy × strategy combinations run at once on identical seeded traffic, with results written to CSV.
- **Live Swing dashboard:** switch strategy, cache policy and cache size while it runs, kill and recover servers, and watch the circuit breakers react.
- **107 JUnit tests**, a Maven wrapper build, and every setting in one properties file.

## Results

`app.Benchmark`, 60 s per run with default settings: 10 req/s, 100 keys with Zipf(1.0) popularity, 4 servers × 5 cache entries, seed 42, 1% chance a server crashes after each request. About 580 requests per run. Full results are in [docs/benchmark-results.csv](docs/benchmark-results.csv).

**Cache hit ratio / average end-to-end latency**

| Strategy | LRU | LFU | ARC |
|---|---|---|---|
| latency-aware | 20.9% / 85.3 ms | 30.1% / 75.8 ms | 26.0% / 79.8 ms |
| least-connections | 19.7% / 86.5 ms | 28.6% / 77.4 ms | 25.5% / 80.6 ms |
| round-robin | 20.9% / 88.2 ms | 30.1% / 78.5 ms | 25.0% / 84.3 ms |
| consistent-hash | 49.5% / 58.4 ms | **53.2% / 54.6 ms** | 49.6% / 58.4 ms |

What the numbers show:

- **Consistent hashing roughly doubles the hit ratio** (49.5–53.2% vs 19.7–30.1%) and **cuts average latency by 27–32%** against the best other strategy for each cache policy. Every other strategy lets all four servers cache the same hot keys. Pinning each key to one server turns 4 × 5 cache slots into 20 distinct entries.
- **The cost is network distance.** Consistent hashing ignores where the client is, so average network time is 6.0 ms vs 3.2–3.5 ms for latency-aware routing. With 100 ms cache misses, the trade is clearly worth it. With cheap misses or long links it might not be.
- **LFU beats LRU by about 44% in hit ratio** (30.1% vs 20.9% with latency-aware routing), because Zipf popularity is stable and frequency is the better signal.
- **ARC lands in between.** It adapts toward frequency but pays for its recency side on this workload. Its strength is workloads whose hot set shifts, or one-off scans; a unit test shows it keeping hot keys through a scan that wipes out LRU.
- **Round-robin spreads load most evenly** (busiest server 29% of requests vs 31–39%), but evenness alone doesn't buy hits or latency.

## Architecture

```mermaid
flowchart LR
    G["Request generator<br/>Zipf keys, random client node"] --> Q["Bounded priority queue<br/>priority, then FIFO"]
    Q --> W["Worker pool"]
    W --> LB["Load balancer"]
    LB -->|"servers whose circuit<br/>breaker allows traffic"| S["Balancing strategy"]
    S -->|"network hop:<br/>shortest-path ms"| SV["Server + cache<br/>LRU / LFU / ARC"]
    SV -->|"hit: fast / miss: 100 ms"| M["Metrics"]
    H["Health checker"] -.->|"ping every second"| SV
    H -.-> CB["Circuit breakers"]
    LB --- CB
    M --> D["Dashboard / Benchmark"]
```

**A request's life:**

1. The generator picks a key (Zipf-distributed), a priority and a client node, and queues the request. If the queue is full, the request is rejected and counted.
2. A worker takes the highest-priority, oldest request. The worker blocks on an empty queue instead of polling.
3. The load balancer offers the strategy every server that is reachable from the client's node and whose circuit breaker allows traffic. Each comes with its precomputed shortest-path distance.
4. The request sleeps for that distance, the network hop. If the server turns out to be down, the hop is wasted: the balancer records a failed attempt, tells the breaker, and re-routes immediately to the next choice.
5. The server serves the key from its cache, or does 100 ms of "work" on a miss and caches the result.
6. Queue wait, network and processing times are recorded. They add up exactly to the end-to-end latency.
7. If no server can take a request, it backs off 200 ms and is re-queued, up to 3 times, then dropped.

## Design decisions

**The balancer must discover failures.** An early version read each server's up/down flag directly, which no real balancer can do. Now each server has a circuit breaker with three states:

- **CLOSED:** traffic flows.
- **OPEN:** no traffic. It opens after 3 failed requests in a row, or after one failed health check.
- **HALF_OPEN:** after the open period, one trial request tests the server.

Health checks are direct evidence, so they override the timer: a failed ping keeps the circuit open, and a passing one closes it. An earlier version let the timer win, so during a long outage the breaker kept spending real requests as trials on a server the health check already knew was dead.

**Consistent hashing with virtual nodes.** Each server takes 100 points on a ring of MurmurHash3-mixed hashes, so keys spread evenly (tested: each of 4 servers owns 15–35% of 10,000 keys). When a server is unavailable, only its keys move to the next server on the ring. A test checks that no other key moves.

**Routes are precomputed.** The network is static, so Dijkstra runs once per node at startup (checked against Floyd–Warshall in tests). Routing a request is then a map lookup, with no lock on the hot path. Unreachable servers are skipped explicitly: adding load to a `MAX_VALUE` distance once overflowed and made an unreachable server look best.

**Metrics you can trust.** Latency percentiles come from a ring buffer of recent completions (nearest-rank). Throughput comes from completion timestamps over a sliding window, not counters divided by guesses. The clock can be injected, so the statistics are unit-tested deterministically.

**Reproducible comparisons.** A seed fixes the traffic (keys, priorities, client nodes) and the crash rolls. The benchmark runs all combinations at the same time on identical traffic, so differences come from the policy and strategy, not from luck or machine load.

## Getting started

Requires JDK 19 or newer. Maven is not needed: the wrapper (`mvnw`, or `mvnw.cmd` on Windows) downloads it on first use.

```bash
./mvnw verify                 # compile and run all tests
./mvnw exec:java              # start the simulator and dashboard
java -jar target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar   # or run the packaged jar
```

Run the benchmark (about 60 s; prints a table and writes `benchmark-results.csv`):

```bash
java -cp target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar app.Benchmark
java -cp target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar app.Benchmark my.properties --seconds 30 --csv results.csv
./mvnw exec:java -Dmain.class=app.Benchmark -Dexec.args="--seconds 30"
```

### Dashboard

- **Control Deck:** pause or resume traffic, set the request rate, and switch strategy, cache policy and cache size live. Switching empties the caches where needed and resets the metrics, so the new numbers stand alone.
- **Server cards:** load, work share, hit ratio, cache fill, whether the server is up, and its circuit state as the balancer sees it. **Kill** crashes a server without telling the balancer; **Recover** brings it back.
- **Topology:** the network with live server state. Click a server for details and its recent events.
- **Trends and activity feed:** queue depth, throughput, hit ratio, and routing, cache and health events.

![After killing Server 2: the balancer has opened its circuit](docs/failure-detection.png)

## Configuration

Defaults live in [`src/main/resources/simulator.properties`](src/main/resources/simulator.properties). To change any of them, write a file with only the keys you want and pass it as the first argument:

```bash
printf 'balancer.strategy = consistent-hash\nservers.cachePolicy = arc\n' > my.properties
java -jar target/distributed-cache-load-optimizer-0.1.0-SNAPSHOT.jar my.properties
```

| Key | Default | Meaning |
|---|---|---|
| `network.links` | 19 links, 10 nodes | Undirected links as `nodeA-nodeB:latencyMs` |
| `servers.nodes` | `2, 4, 5, 7` | Nodes that host a server; every other node is a client entry point |
| `servers.cacheCapacity` | `5` | Entries per server cache |
| `servers.cachePolicy` | `lfu` | `lru`, `lfu` or `arc` |
| `balancer.strategy` | `latency-aware` | `latency-aware`, `least-connections`, `round-robin` or `consistent-hash` |
| `balancer.loadWeight` | `5` | Latency-aware score = distance + loadWeight × requests in flight |
| `balancer.failureProbability` | `0.01` | Chance a server crashes after completing a request |
| `balancer.recoveryMillis` | `5000` | How long a crashed server stays down |
| `health.checkMillis` | `1000` | Health check interval; `0` turns checks off |
| `breaker.failureThreshold` | `3` | Failed requests in a row that open a circuit |
| `breaker.openMillis` | `2000` | How long an open circuit waits before a trial request |
| `queue.capacity` | `100` | Requests the queue holds before rejecting |
| `workers.threads` | `6` | Worker threads |
| `generator.ratePerSecond` | `10` | Starting rate, 1–25 (the dashboard slider changes it live) |
| `generator.keyCount` | `100` | Requests ask for keys 1..keyCount |
| `generator.zipfExponent` | `1.0` | Key popularity skew: 0 = uniform, 1 ≈ web traffic |
| `generator.seed` | `random` | A number makes traffic and crashes repeatable |

Every value is validated at startup, with a message that names the key, for example `servers.nodes: node 42 is not in any network link`.

## Project structure

```
src/main/java
├── app/           Main (dashboard app) and Benchmark (side-by-side comparison)
├── cache/         Cache interface; LRU, LFU and ARC implementations; CachePolicy
├── config/        SimulationConfig: loads, merges and validates settings
├── loadbalancer/  LoadBalancer, the four strategies, CircuitBreaker, HealthSettings
├── metrics/       Thread-safe Metrics and immutable MetricsSnapshot
├── model/         Request (priority, then arrival order) and Server
├── monitoring/    Snapshots and the event log behind the dashboard
├── queue/         Bounded, blocking priority queue
├── routing/       Weighted graph and Dijkstra
├── simulation/    SimulationEngine, request generator, Zipf distribution
└── ui/            Swing dashboard
```

## Testing

107 JUnit 5 tests in 18 classes, run with `./mvnw verify`. They cover:

- **Caches:** eviction order and LFU's recency tie-break, and ARC's ghost lists, adaptation and scan resistance.
- **Routing:** Dijkstra checked against Floyd–Warshall, and unreachable nodes.
- **Strategies:** each strategy's choice, and hash-ring spread and stability when a server leaves.
- **Load balancer:** unreachable servers, routing from the client's node, load against distance, and latency stages that add up to the total.
- **Failures:** retry then drop, exact recovery timing, every circuit-breaker transition, detection through failed requests and health checks, and kill/recover.
- **Queue:** capacity, priority then FIFO ordering, blocking, and interrupts.
- **Metrics:** percentiles, throughput windows, reset, and an injected clock.
- **Generator and config:** Zipf probabilities and seeding, generator limits, config parsing and every validation rule.
- **End to end:** engine lifecycle and the benchmark's output.

## Limitations

- **Real-time simulation.** Network hops and cache misses are real `Thread.sleep` calls, so a run takes wall-clock time, and timings carry a millisecond or so of scheduler noise.
- **One fixed miss cost.** A miss always costs 100 ms, so p95/p99 are dominated by misses and differ little between strategies. The average and p50 show the differences.
- **The system is never overloaded.** The generator tops out at 25 req/s, well under what 6 workers can handle, so the load-aware strategies (latency-aware, least-connections) rarely get to show their advantage.
- **Stable popularity.** Key popularity never changes during a run, which favors LFU over ARC.
- **Crashes only.** A server is either up or down. There are no slow or partially failing servers.

## Tech stack

Java 19 (modules, records, switch expressions), `java.util.concurrent`, Swing, Maven, JUnit 5.
