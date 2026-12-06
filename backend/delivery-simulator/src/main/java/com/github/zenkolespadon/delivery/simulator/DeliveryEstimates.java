package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.delivery.DeliveryStatus;
import com.github.zenkolespadon.delivery.event.GeoPoint;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

final class DeliveryEstimates {
    private static final double NOMINAL_SPEED_KMH = 28;
    private static final long AVG_PARCEL_SECONDS = 14 * 60;

    private DeliveryEstimates() {
    }

    static long initialSeconds(DeliveryRoutePlanner.Plan plan) {
        return Math.max(60, Math.round((plan.pickup().etaSeconds() + plan.dropoff().etaSeconds())
                * ThreadLocalRandom.current().nextDouble(1.04, 1.16)));
    }

    static long nominalRouteSeconds(List<GeoPoint> route) {
        return Math.max(60, Math.round(RouteGeometry.lengthKm(route) / NOMINAL_SPEED_KMH * 3600));
    }

    static long remainingSeconds(SimulatedDriver driver, double trafficMultiplier, double speedKmh) {
        if (!driver.hasDelivery() || driver.isDelivered()) return 0;

        double assumedSpeed = speedKmh > 0 ? speedKmh : NOMINAL_SPEED_KMH / trafficMultiplier;
        long seconds = Math.round(driver.remainingDistanceKm() / assumedSpeed * 3600);
        if (driver.deliveryStatus() == DeliveryStatus.ASSIGNED || driver.isAwaitingDropoffRoute()) {
            seconds += Math.round(driver.plannedDropoffEtaSeconds() * trafficMultiplier);
        }
        return seconds;
    }

    static long delaySeconds(SimulatedDriver driver, long remainingSeconds, Instant now) {
        if (driver.promisedDeliveryAt() == null || driver.isDelivered()) return 0;
        return Math.max(0, Duration.between(driver.promisedDeliveryAt(), now.plusSeconds(remainingSeconds)).getSeconds());
    }

    static long operationSeconds(int remainingParcels, int drivers) {
        return (long) Math.ceil((double) remainingParcels / drivers) * AVG_PARCEL_SECONDS;
    }
}
