package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.driver.DriverStatus;
import com.github.zenkolespadon.delivery.event.GeoPoint;
import com.github.zenkolespadon.delivery.event.GpsEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DeliverySimulatorSchedulerTest {
    @Test
    void pendingRoutingForOneDriverDoesNotBlockAnotherDriver() {
        var publisher = mock(SimulationEventPublisher.class);
        var planner = mock(DeliveryRoutePlanner.class);
        when(publisher.topicsReady()).thenReturn(false, true);
        var slowRoute = new CompletableFuture<DeliveryRoutePlanner.Plan>();
        var requests = new AtomicInteger();
        when(planner.plan(any(), any())).thenAnswer(call -> {
            if (requests.getAndIncrement() == 0) return slowRoute;
            GeoPoint start = call.getArgument(0);
            SimulatedDelivery delivery = call.getArgument(1);
            return CompletableFuture.completedFuture(new DeliveryRoutePlanner.Plan(
                    new DeliveryRoutePlanner.Route(List.of(start, delivery.pickup()), "OSRM", 120),
                    new DeliveryRoutePlanner.Route(List.of(delivery.pickup(), delivery.dropoff()), "OSRM", 300)));
        });

        var scheduler = new DeliverySimulatorScheduler(new DeliverySimulationProperties(true, 2, 2000),
                publisher, planner);
        scheduler.initializeDrivers();
        scheduler.publishGpsEvents();
        verifyNoInteractions(planner);
        scheduler.publishGpsEvents();
        scheduler.publishGpsEvents();
        scheduler.publishGpsEvents();

        var samples = ArgumentCaptor.forClass(GpsEvent.class);
        verify(publisher, times(6)).gps(samples.capture());
        verify(publisher).assigned(any());
        assertThat(samples.getAllValues().subList(4, 6)).satisfiesExactly(waiting -> {
            assertThat(waiting.driverId()).isEqualTo("driver_1");
            assertThat(waiting.status()).isEqualTo(DriverStatus.AVAILABLE);
            assertThat(waiting.pendingParcels()).isEqualTo(49);
            assertThat(waiting.deliveryId()).isNull();
        }, driving -> {
            assertThat(driving.driverId()).isEqualTo("driver_2");
            assertThat(driving.status()).isIn(DriverStatus.DRIVING, DriverStatus.DELAYED);
            assertThat(driving.routeSource()).isEqualTo("OSRM");
            assertThat(driving.initialEtaSeconds()).isGreaterThanOrEqualTo(420);
            assertThat(driving.currentEtaSeconds()).isPositive();
            assertThat(driving.estimatedOperationEtaSeconds()).isPositive();
        });
    }
}
