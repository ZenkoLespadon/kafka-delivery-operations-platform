package com.github.zenkolespadon.delivery.simulator;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

final class TrafficSimulation {
    private final Map<String, TrafficState> trafficStates = new HashMap<>();

    void clear() {
        trafficStates.clear();
    }

    double multiplier(SimulatedDriver driver, Instant now) {
        if (!driver.hasDelivery()) {
            return 1.0;
        }

        TrafficState currentState = trafficStates.get(driver.driverId());

        if (currentState != null && currentState.expiresAt().isAfter(now)) {
            return currentState.multiplier();
        }

        double centerLoad = RouteGeometry.distanceKm(driver.lat(), driver.lng(), 43.6045, 1.4440) < 1.8 ? 0.15 : 0.0;

        if (ThreadLocalRandom.current().nextDouble() < 0.08) {
            double incidentLoad = ThreadLocalRandom.current().nextDouble(0.35, 0.95);
            long durationSeconds = ThreadLocalRandom.current().nextLong(30, 91);
            TrafficState nextState = new TrafficState(1.0 + centerLoad + incidentLoad, now.plusSeconds(durationSeconds));
            trafficStates.put(driver.driverId(), nextState);
            return nextState.multiplier();
        }

        TrafficState nextState = new TrafficState(1.0 + centerLoad, now.plusSeconds(ThreadLocalRandom.current().nextLong(20, 46)));
        trafficStates.put(driver.driverId(), nextState);
        return nextState.multiplier();
    }

    double speedKmh(SimulatedDriver driver, double trafficMultiplier) {
        if (!driver.hasRouteGeometry()) {
            return 0.0;
        }

        return Math.max(14.0, ThreadLocalRandom.current().nextDouble(26.0, 40.0) / trafficMultiplier);
    }

    private record TrafficState(double multiplier, Instant expiresAt) {
    }
}
