package com.github.zenkolespadon.delivery.streams;

import com.github.zenkolespadon.delivery.event.DelayObservation;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

public record DelayWindowStats(
        String driverId,
        Set<String> eventIds,
        long maxDelaySeconds,
        long totalDelaySeconds,
        Instant lastEventTimestamp
) {
    static DelayWindowStats empty() {
        return new DelayWindowStats(null, Set.of(), 0, 0, Instant.EPOCH);
    }

    DelayWindowStats add(DelayObservation observation) {
        // The outbox can resend an observation if it stops after Kafka acknowledges it.
        if (eventIds.contains(observation.eventId())) return this;

        var ids = new HashSet<>(eventIds);
        ids.add(observation.eventId());
        return new DelayWindowStats(observation.driverId(), Set.copyOf(ids),
                Math.max(maxDelaySeconds, observation.delaySeconds()),
                totalDelaySeconds + observation.delaySeconds(),
                lastEventTimestamp.isAfter(observation.eventTimestamp())
                        ? lastEventTimestamp : observation.eventTimestamp());
    }

    int count() {
        return eventIds.size();
    }

    long averageDelaySeconds() {
        return count() == 0 ? 0 : Math.round((double) totalDelaySeconds / count());
    }
}
