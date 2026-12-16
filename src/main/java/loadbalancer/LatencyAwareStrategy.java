package loadbalancer;

import model.Request;

import java.util.List;

/**
 * Lowest {@code latency + loadWeight x requests in flight} wins: prefers nearby servers, but a
 * busy one loses to an idle one a little further away. Ties go to the earlier server.
 */
final class LatencyAwareStrategy implements BalancingStrategy {

    private final int loadWeight;

    LatencyAwareStrategy(int loadWeight) {
        this.loadWeight = loadWeight;
    }

    @Override
    public Candidate choose(Request request, List<Candidate> candidates) {
        Candidate best = null;
        long bestScore = Long.MAX_VALUE;
        for (Candidate c : candidates) {
            long score = c.latencyMillis() + (long) loadWeight * c.server().getCurrentLoad();
            if (score < bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }
}
