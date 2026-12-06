package com.github.zenkolespadon.delivery.event;

import java.time.Instant;

public record DelayObservation(
        String eventId,
        String simulationRunId,
        String driverId,
        long delaySeconds,
        Instant eventTimestamp
) {
    public static final long CRITICAL_DELAY_SECONDS = 300;
}
