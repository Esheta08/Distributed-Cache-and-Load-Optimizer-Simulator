package loadbalancer;

import model.Request;
import model.Server;

import java.util.List;

/**
 * Picks which server handles a request. Implementations must be thread-safe: workers call
 * {@link #choose} concurrently.
 */
public interface BalancingStrategy {

    /** A server that is up and reachable from the request's origin, with its network distance. */
    record Candidate(Server server, int latencyMillis) {
    }

    /**
     * @param candidates servers that are up and reachable from the request's origin, in the order
     *                   they were added; never empty
     * @return one of the candidates
     */
    Candidate choose(Request request, List<Candidate> candidates);

    /** Called once per server as it joins, before any request is routed. */
    default void serverAdded(Server server) {
    }
}
