package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.event.GeoPoint;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Component
class DeliveryRoutePlanner {
    private final OsrmRoutePlanner osrm;
    private final ExecutorService workers = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), Thread.ofPlatform().name("delivery-routing-", 0).factory());

    DeliveryRoutePlanner(OsrmRoutePlanner osrm) {
        this.osrm = osrm;
    }

    CompletableFuture<Plan> plan(GeoPoint start, SimulatedDelivery delivery) {
        return CompletableFuture.supplyAsync(() -> {
            Route pickup = route(start, delivery.pickup());
            // Start the second leg at the exact end of the snapped pickup route.
            Route dropoff = route(pickup.geometry().getLast(), delivery.dropoff());
            return new Plan(pickup, dropoff);
        }, workers);
    }

    private Route route(GeoPoint start, GeoPoint destination) {
        var road = osrm.route(start.lat(), start.lng(), destination.lat(), destination.lng());
        var geometry = road.orElseGet(() -> RouteGeometry.fallback(start.lat(), start.lng(),
                destination.lat(), destination.lng()));
        return new Route(geometry, road.isPresent() ? "OSRM" : "FALLBACK",
                DeliveryEstimates.nominalRouteSeconds(geometry));
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }

    record Plan(Route pickup, Route dropoff) {
    }

    record Route(List<GeoPoint> geometry, String source, long etaSeconds) {
    }
}
