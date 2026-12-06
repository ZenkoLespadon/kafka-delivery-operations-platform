package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.event.GeoPoint;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryEstimatesTest {
    @Test
    void estimatesRemainingDistanceAndKeepsTheOriginalPromiseDuringTraffic() {
        var origin = new GeoPoint(43.6, 1.44);
        var pickup = new GeoPoint(43.61, 1.44);
        var dropoff = new GeoPoint(43.61, 1.45);
        var plan = new DeliveryRoutePlanner.Plan(
                new DeliveryRoutePlanner.Route(List.of(origin, pickup), "OSRM", 140),
                new DeliveryRoutePlanner.Route(List.of(pickup, dropoff), "OSRM", 100));
        var driver = new SimulatedDriver("driver_1", origin.lat(), origin.lng());
        Instant now = Instant.parse("2026-07-06T10:00:00Z");
        Instant promise = now.plusSeconds(300);
        driver.assignDelivery(new SimulatedDelivery("delivery-1", "parcel-1", "hub", pickup, dropoff),
                plan, 300, promise);

        long normal = DeliveryEstimates.remainingSeconds(driver, 1, 28);
        long inTraffic = DeliveryEstimates.remainingSeconds(driver, 2, 14);
        assertThat(normal).isLessThan(300);
        assertThat(inTraffic).isGreaterThan(300);
        assertThat(DeliveryEstimates.delaySeconds(driver, normal, now)).isZero();
        assertThat(DeliveryEstimates.delaySeconds(driver, inTraffic, now)).isEqualTo(inTraffic - 300);
        assertThat(driver.promisedDeliveryAt()).isEqualTo(promise);

        driver.moveAlongRouteKm(10);
        driver.markPickedUp();
        assertThat(DeliveryEstimates.remainingSeconds(driver, 1, 0)).isEqualTo(100);
        driver.startDropoffRoute();
        driver.moveAlongRouteKm(10);
        driver.markDelivered();
        assertThat(driver.routeGeometry()).isEmpty();
        assertThat(DeliveryEstimates.remainingSeconds(driver, 1, 0)).isZero();
        assertThat(DeliveryEstimates.delaySeconds(driver, 0, promise.plusSeconds(50))).isZero();
    }
}
