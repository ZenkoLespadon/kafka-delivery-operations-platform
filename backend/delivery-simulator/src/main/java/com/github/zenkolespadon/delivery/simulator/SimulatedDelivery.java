package com.github.zenkolespadon.delivery.simulator;


import com.github.zenkolespadon.delivery.event.GeoPoint;

public record SimulatedDelivery(
        String deliveryId,
        String parcelId,
        String pickupName,
        GeoPoint pickup,
        GeoPoint dropoff
) {
}
