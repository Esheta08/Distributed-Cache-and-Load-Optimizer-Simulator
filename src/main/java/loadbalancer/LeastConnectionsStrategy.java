package loadbalancer;

import model.Request;

import java.util.List;

/** Fewest requests in flight wins; ties go to the nearer server, then the earlier one. */
final class LeastConnectionsStrategy implements BalancingStrategy {

    @Override
    public Candidate choose(Request request, List<Candidate> candidates) {
        Candidate best = null;
        int bestLoad = Integer.MAX_VALUE;
        for (Candidate c : candidates) {
            int load = c.server().getCurrentLoad();
            if (load < bestLoad || (load == bestLoad && c.latencyMillis() < best.latencyMillis())) {
                bestLoad = load;
                best = c;
            }
        }
        return best;
    }
}
