package loadbalancer;

import model.Request;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Takes the available servers in turn, ignoring distance and load. */
final class RoundRobinStrategy implements BalancingStrategy {

    private final AtomicLong next = new AtomicLong();

    @Override
    public Candidate choose(Request request, List<Candidate> candidates) {
        return candidates.get((int) Math.floorMod(next.getAndIncrement(), (long) candidates.size()));
    }
}
