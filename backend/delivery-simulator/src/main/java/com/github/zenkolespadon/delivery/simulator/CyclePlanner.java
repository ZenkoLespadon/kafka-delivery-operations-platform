package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.event.GeoPoint;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

final class CyclePlanner {
    static final int PARCELS_PER_CYCLE = 50;
    private static final double KM_TO_LAT_DEGREES = 1.0 / 111.0;
    private static final double SPAWN_ANCHOR_JITTER_KM = 0.9;
    private static final double ROUTE_ANCHOR_JITTER_KM = 1.4;
    private static final double MIN_ROUTE_DISTANCE_KM = 4.5;
    private static final List<GeoPoint> SPAWN_ANCHORS = List.of(
            new GeoPoint(43.6045, 1.4440),
            new GeoPoint(43.6176, 1.4244),
            new GeoPoint(43.6262, 1.4766),
            new GeoPoint(43.5837, 1.4484),
            new GeoPoint(43.5965, 1.4039),
            new GeoPoint(43.6374, 1.3897),
            new GeoPoint(43.5609, 1.4670),
            new GeoPoint(43.6002, 1.4312),
            new GeoPoint(43.6163, 1.4626),
            new GeoPoint(43.5917, 1.4813)
    );
    private static final List<GeoPoint> ROUTE_ANCHORS = SPAWN_ANCHORS;
    private static final List<PickupPoint> PICKUP_POINTS = List.of(
            new PickupPoint("Capitole Hub", new GeoPoint(43.6045, 1.4440)),
            new PickupPoint("Compans Store", new GeoPoint(43.6111, 1.4344)),
            new PickupPoint("Minimes Locker", new GeoPoint(43.6242, 1.4358)),
            new PickupPoint("Jolimont Pickup", new GeoPoint(43.6163, 1.4626)),
            new PickupPoint("Balma Parcel Point", new GeoPoint(43.6136, 1.5007)),
            new PickupPoint("Rangueil Depot", new GeoPoint(43.5609, 1.4670)),
            new PickupPoint("Saint-Cyprien Hub", new GeoPoint(43.5970, 1.4254)),
            new PickupPoint("Purpan Locker", new GeoPoint(43.6131, 1.3976)),
            new PickupPoint("Blagnac Pickup", new GeoPoint(43.6374, 1.3897)),
            new PickupPoint("Cote Pavee Pickup", new GeoPoint(43.5917, 1.4813))
    );

    private CyclePlanner() {
    }

    static GeoPoint spawn(int index) {
        return randomPointNear(SPAWN_ANCHORS.get(index % SPAWN_ANCHORS.size()), SPAWN_ANCHOR_JITTER_KM);
    }

    static Map<String, Queue<SimulatedDelivery>> plan(List<SimulatedDriver> drivers, String runId, int cycle) {
        Map<String, Queue<SimulatedDelivery>> queues = new HashMap<>();
        for (SimulatedDriver driver : drivers) {
            queues.put(driver.driverId(), new ArrayDeque<>());
        }
        for (int i = 0; i < PARCELS_PER_CYCLE; i++) {
            int driverIndex = i % drivers.size();
            int pickupIndex = Math.floorMod(driverIndex + (i / drivers.size()) * 3 + cycle - 1, PICKUP_POINTS.size());
            var hub = PICKUP_POINTS.get(pickupIndex);
            GeoPoint pickup = randomPointNear(hub.location(), 0.25);
            GeoPoint dropoff = randomDistantDestination(pickup.lat(), pickup.lng());
            var parcel = new SimulatedDelivery(
                    "cycle_%d_delivery_%s".formatted(cycle, UUID.randomUUID()),
                    "run_%s_cycle_%d_parcel_%04d".formatted(runId.substring(0, 8), cycle, i + 1),
                    hub.name(), pickup, dropoff);
            queues.get(drivers.get(driverIndex).driverId()).add(parcel);
        }
        for (SimulatedDriver driver : drivers) {
            driver.startNewCycle(queues.get(driver.driverId()).size());
        }
        return queues;
    }

    private static GeoPoint randomDistantDestination(double startLat, double startLng) {
        List<GeoPoint> candidates = ROUTE_ANCHORS.stream()
                .filter(anchor -> RouteGeometry.distanceKm(startLat, startLng, anchor.lat(), anchor.lng()) >= MIN_ROUTE_DISTANCE_KM)
                .toList();

        if (candidates.isEmpty()) {
            candidates = ROUTE_ANCHORS;
        }

        GeoPoint anchor = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        return randomPointNear(anchor, ROUTE_ANCHOR_JITTER_KM);
    }

    private static GeoPoint randomPointNear(GeoPoint anchor, double radiusKm) {
        double radiusDegrees = radiusKm * KM_TO_LAT_DEGREES;
        double latitudeCorrection = Math.cos(Math.toRadians(anchor.lat()));
        double lat = anchor.lat() + ThreadLocalRandom.current().nextDouble(-radiusDegrees, radiusDegrees);
        double lng = anchor.lng() + ThreadLocalRandom.current().nextDouble(-radiusDegrees, radiusDegrees) / latitudeCorrection;

        return new GeoPoint(lat, lng);
    }

    private record PickupPoint(String name, GeoPoint location) {
    }
}
