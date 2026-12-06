package com.github.zenkolespadon.delivery.tracking;

import com.github.zenkolespadon.delivery.event.GpsEvent;

import java.util.List;

final class ProjectedDriverState {
    private ProjectedDriverState() {
    }

    static DriverLiveState from(GpsEvent event) {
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
                GpsEventPolicy.runId(event)
        );
    }
}