package loadbalancer;

import model.Request;
import model.Server;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * Sends each key to the same server every time, so the servers' caches hold different keys
 * instead of all caching the same hot ones. Servers sit at {@value #VIRTUAL_NODES} points on a
 * hash ring; a key goes to the first server clockwise from its hash. When that server is down
 * or unreachable, the key moves to the next one on the ring, and only that server's keys move.
 * Ignores distance and load.
 */
final class ConsistentHashStrategy implements BalancingStrategy {

    static final int VIRTUAL_NODES = 100;

    private final NavigableMap<Integer, Integer> ring = new ConcurrentSkipListMap<>();

    @Override
    public void serverAdded(Server server) {
        for (int v = 0; v < VIRTUAL_NODES; v++) {
            ring.put(mix(server.getServerId() * 1_000_003 + v), server.getServerId());
        }
    }

    @Override
    public Candidate choose(Request request, List<Candidate> candidates) {
        Map<Integer, Candidate> byId = new HashMap<>();
        for (Candidate c : candidates) {
            byId.put(c.server().getServerId(), c);
        }

        int hash = mix(request.getRequestId());
        for (int serverId : ring.tailMap(hash, true).values()) {
            Candidate c = byId.get(serverId);
            if (c != null) {
                return c;
            }
        }
        for (int serverId : ring.headMap(hash, false).values()) {   // wrap around
            Candidate c = byId.get(serverId);
            if (c != null) {
                return c;
            }
        }
        return candidates.get(0);   // only if a candidate was never registered with serverAdded
    }

    /** Server that owns {@code key} when every server is available (for tests). */
    int ownerOf(int key) {
        Map.Entry<Integer, Integer> e = ring.ceilingEntry(mix(key));
        return (e != null ? e : ring.firstEntry()).getValue();
    }

    /** MurmurHash3's 32-bit finalizer: spreads nearby integers evenly over the ring. */
    static int mix(int h) {
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h;
    }
}
