package com.github.zenkolespadon.delivery.streams;

import com.github.zenkolespadon.delivery.event.DelayObservation;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class DelayWindowStatsTest {
    @Test
    void accumulatesDelayOncePerObservationAndDoesNotMoveEventTimeBackwards() {
        Instant now = Instant.parse("2026-07-06T10:00:00Z");
        var first = new DelayObservation("1", "session", "driver_1", 60, now);
        var second = new DelayObservation("2", "session", "driver_1", 120, now.plusSeconds(20));
        var third = new DelayObservation("3", "session", "driver_1", 300, now.plusSeconds(10));
        var stats = DelayWindowStats.empty().add(first).add(second).add(first).add(third);

        assertThat(stats.driverId()).isEqualTo("driver_1");
        assertThat(stats.count()).isEqualTo(3);
        assertThat(stats.maxDelaySeconds()).isEqualTo(300);
        assertThat(stats.averageDelaySeconds()).isEqualTo(160);
        assertThat(stats.lastEventTimestamp()).isEqualTo(now.plusSeconds(20));
    }
}
