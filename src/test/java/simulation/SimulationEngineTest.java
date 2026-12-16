package simulation;

import cache.CachePolicy;
import config.SimulationConfig;
import loadbalancer.Strategy;
import metrics.MetricsSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationEngineTest {

    @Test
    void buildsServersWithTheConfiguredCacheAndProcessesTraffic() throws InterruptedException {
        SimulationConfig config = SimulationConfig.defaults()
                .with(CachePolicy.ARC, Strategy.CONSISTENT_HASH)
                .withSeed(3);
        SimulationEngine engine = new SimulationEngine(config);

        assertEquals(config.serverNodes().size(), engine.balancer().getServerSnapshots().size());
        assertEquals(config.cacheCapacity(), engine.balancer().getServerSnapshots().get(0).getCacheCapacity());

        engine.start();
        Thread.sleep(1500);
        engine.stop();

        MetricsSnapshot s = engine.metrics().snapshot();
        assertTrue(s.getCompletedRequests() > 0, "completed " + s.getCompletedRequests());
    }

    @Test
    void stopEndsTheGeneratorAndEveryWorker() throws InterruptedException {
        SimulationEngine engine = new SimulationEngine(SimulationConfig.defaults().withSeed(1));
        engine.start();
        Thread.sleep(300);
        assertTrue(engine.generator().isGenerating());
        assertFalse(engine.isTerminated());

        engine.stop();

        assertTrue(engine.isTerminated());
    }

    @Test
    void operatorControlsChangeTheRunningSimulation() {
        SimulationEngine engine = new SimulationEngine(SimulationConfig.defaults().withSeed(2));
        engine.metrics().recordCompletion(true, 0, 0, 1);

        engine.switchStrategy(Strategy.ROUND_ROBIN);
        assertEquals(Strategy.ROUND_ROBIN, engine.strategy());
        assertEquals(0, engine.metrics().snapshot().getCompletedRequests(), "switching resets metrics");

        engine.switchCache(CachePolicy.LRU, 9);
        assertEquals(CachePolicy.LRU, engine.cachePolicy());
        assertTrue(engine.balancer().getServerSnapshots().stream().allMatch(s -> s.getCacheCapacity() == 9));

        int id = engine.config().serverNodes().get(0);
        assertTrue(engine.killServer(id));
        assertFalse(engine.killServer(id), "already down");
        assertTrue(engine.recoverServer(id));
        assertFalse(engine.killServer(999), "no such server");
        engine.stop();
    }

    @Test
    void startsOnlyOnce() {
        SimulationEngine engine = new SimulationEngine(SimulationConfig.defaults().withSeed(1));
        engine.start();
        try {
            assertThrows(IllegalStateException.class, engine::start);
        } finally {
            engine.stop();
        }
    }
}
