package loadbalancer;

import loadbalancer.BalancingStrategy.Candidate;
import model.Request;
import model.Server;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StrategyTest {

    private static Candidate at(int serverId, int latency, int load) {
        Server server = new Server(serverId, 2);
        for (int i = 0; i < load; i++) {
            server.increaseLoad();
        }
        return new Candidate(server, latency);
    }

    private static Request key(int key) {
        return new Request(key, 1, 0);
    }

    private static int chosen(BalancingStrategy strategy, int key, List<Candidate> candidates) {
        return strategy.choose(key(key), candidates).server().getServerId();
    }

    @Test
    void latencyAwareWeighsDistanceAgainstLoad() {
        BalancingStrategy s = Strategy.LATENCY_AWARE.create(5);
        assertEquals(1, chosen(s, 1, List.of(at(1, 2, 0), at(2, 4, 0))), "nearer wins when idle");
        assertEquals(2, chosen(s, 1, List.of(at(1, 2, 1), at(2, 4, 0))), "2 + 5 > 4");
    }

    @Test
    void leastConnectionsIgnoresDistanceButBreaksTiesWithIt() {
        BalancingStrategy s = Strategy.LEAST_CONNECTIONS.create(5);
        assertEquals(2, chosen(s, 1, List.of(at(1, 1, 3), at(2, 50, 1))));
        assertEquals(2, chosen(s, 1, List.of(at(1, 9, 0), at(2, 3, 0))));
    }

    @Test
    void roundRobinCyclesThroughCandidates() {
        BalancingStrategy s = Strategy.ROUND_ROBIN.create(5);
        List<Candidate> candidates = List.of(at(1, 1, 0), at(2, 1, 0), at(3, 1, 0));
        List<Integer> picks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            picks.add(chosen(s, i, candidates));
        }
        assertEquals(List.of(1, 2, 3, 1, 2, 3), picks);
    }

    @Test
    void consistentHashSendsAKeyToTheSameServerEveryTime() {
        BalancingStrategy s = Strategy.CONSISTENT_HASH.create(5);
        List<Candidate> candidates = List.of(at(2, 1, 0), at(4, 9, 0), at(5, 3, 0), at(7, 2, 0));
        candidates.forEach(c -> s.serverAdded(c.server()));

        for (int key = 1; key <= 50; key++) {
            int first = chosen(s, key, candidates);
            for (int again = 0; again < 3; again++) {
                assertEquals(first, chosen(s, key, candidates));
            }
        }
    }

    @Test
    void consistentHashSpreadsKeysAcrossServers() {
        ConsistentHashStrategy s = new ConsistentHashStrategy();
        int[] ids = {2, 4, 5, 7};
        for (int id : ids) {
            s.serverAdded(new Server(id, 2));
        }
        Map<Integer, Integer> keysPerServer = new HashMap<>();
        for (int key = 1; key <= 10_000; key++) {
            keysPerServer.merge(s.ownerOf(key), 1, Integer::sum);
        }
        for (int id : ids) {
            int share = keysPerServer.getOrDefault(id, 0);
            assertTrue(share > 1500 && share < 3500, "server " + id + " owns " + share + " of 10000 keys");
        }
    }

    @Test
    void consistentHashMovesOnlyTheFailedServersKeys() {
        BalancingStrategy s = Strategy.CONSISTENT_HASH.create(5);
        List<Candidate> all = List.of(at(2, 1, 0), at(4, 1, 0), at(5, 1, 0), at(7, 1, 0));
        all.forEach(c -> s.serverAdded(c.server()));
        List<Candidate> without5 = all.stream().filter(c -> c.server().getServerId() != 5).toList();

        int moved = 0;
        for (int key = 1; key <= 1000; key++) {
            int before = chosen(s, key, all);
            int after = chosen(s, key, without5);
            if (before == 5) {
                assertNotEquals(5, after);
                moved++;
            } else {
                assertEquals(before, after, "key " + key + " should stay on server " + before);
            }
        }
        assertTrue(moved > 0);
    }

    @Test
    void parsesSettingsNames() {
        assertEquals(Strategy.CONSISTENT_HASH, Strategy.fromId("Consistent-Hash"));
        assertEquals(Strategy.LEAST_CONNECTIONS, Strategy.fromId("least-connections"));
        assertThrows(IllegalArgumentException.class, () -> Strategy.fromId("random"));
    }
}
