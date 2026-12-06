package com.github.zenkolespadon.delivery.event;

import java.time.Instant;

public record DelayObservation(
        String eventId,
        String simulationRunId,
        String driverId,
        long delaySeconds,
        Instant eventTimestamp
) {
}
