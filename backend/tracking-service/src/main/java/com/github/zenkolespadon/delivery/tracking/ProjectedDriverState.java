package com.github.zenkolespadon.delivery.tracking;

import com.github.zenkolespadon.delivery.event.DelayObservation;
import com.github.zenkolespadon.delivery.event.GpsEvent;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

final class ProjectedDriverState {
    private ProjectedDriverState() {
    }

    static DriverLiveState from(GpsEvent event, DriverLiveState previous) {
        String runId = GpsEventPolicy.runId(event);
        boolean sameDelivery = previous != null && runId.equals(previous.simulationRunId())
                && Objects.equals(event.deliveryId(), previous.deliveryId());
        Instant delayedSince = sameDelivery ? previous.delayedSince() : null;
        Instant criticallyDelayedSince = sameDelivery ? previous.criticallyDelayedSince() : null;
        return new DriverLiveState(
                event.driverId(),
                event.deliveryId(),
                event.lat(),
                event.lng(),
                event.routeStartLat(),
                event.routeStartLng(),
                event.routeEndLat(),
                event.routeEndLng(),
                event.pickup(),
                event.pickupName(),
                event.dropoff(),
                event.routeGeometry() == null ? List.of() : event.routeGeometry(),
                event.routeSource() == null ? "NONE" : event.routeSource(),
                event.deliveryStatus() == null ? null : event.deliveryStatus().name(),
                event.parcelId(),
                event.parcelStatus() == null ? null : event.parcelStatus().name(),
                event.initialEtaSeconds(),
                event.currentEtaSeconds(),
                event.delaySeconds(),
                0,
                event.delayed(),
                event.trafficMultiplier(),
                event.totalParcels(),
                event.pendingParcels(),
                event.activeParcels(),
                event.deliveredParcels(),
                event.driverAssignedParcels(),
                event.driverDeliveredParcels(),
                event.estimatedOperationEtaSeconds(),
                event.progressPercent(),
                event.speedKmh(),
                event.status().name(),
                event.eventTimestamp(),
                event.sequenceNumber(),
                runId,
                thresholdStart(event, 1, delayedSince),
                thresholdStart(event, DelayObservation.CRITICAL_DELAY_SECONDS, criticallyDelayedSince)
        );
    }

    private static Instant thresholdStart(GpsEvent event, long threshold, Instant previousStart) {
        return event.delaySeconds() >= threshold ? Objects.requireNonNullElse(previousStart, event.eventTimestamp()) : null;
    }
}
