package com.github.zenkolespadon.delivery.event;

public final class KafkaTopics {
    public static final String GPS = "gps-events";
    public static final String DELIVERY = "delivery-events";
    public static final String ETA = "eta-updated";
    public static final String GEOFENCE = "geofence-events";
    public static final String VALIDATED_DELAYS = "validated-delay-events";
    public static final String ALERTS = "delivery-alerts";
    public static final String DEAD_LETTER = "dead-letter-events";

    private KafkaTopics() {
    }
}
