package com.github.zenkolespadon.delivery.streams;

import com.github.zenkolespadon.delivery.event.AlertSeverity;
import com.github.zenkolespadon.delivery.event.DelayObservation;
import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.springframework.kafka.support.serializer.JsonSerde;
import org.springframework.stereotype.Component;

import java.time.Duration;

import static com.github.zenkolespadon.delivery.event.DelayObservation.CRITICAL_DELAY_SECONDS;
import static com.github.zenkolespadon.delivery.event.DeliveryAlertEvent.DRIVER_DELAY_WINDOW;

@Component
public class DelayAlertTopology {
    private static final Duration WINDOW_SIZE = Duration.ofMinutes(1);
    private static final Duration GRACE_PERIOD = Duration.ofSeconds(30);
    private static final long WARNING_EVENT_COUNT = 3;

    public KStream<String, DeliveryAlertEvent> build(StreamsBuilder builder) {
        var observationSerde = new JsonSerde<>(DelayObservation.class).ignoreTypeHeaders();
        KStream<String, DeliveryAlertEvent> alerts = builder
                .stream(KafkaTopics.VALIDATED_DELAYS, Consumed.with(Serdes.String(), observationSerde)
                        .withTimestampExtractor((record, partitionTime) ->
                                record.value() instanceof DelayObservation event && event.eventTimestamp() != null
                                        ? event.eventTimestamp().toEpochMilli() : record.timestamp()))
                .filter((key, event) -> event != null && event.delaySeconds() > 0
                        && event.eventId() != null && event.simulationRunId() != null
                        && event.driverId() != null && event.eventTimestamp() != null)
                .groupBy((key, event) -> event.simulationRunId() + ":" + event.driverId(),
                        Grouped.with(Serdes.String(), observationSerde))
                .windowedBy(TimeWindows.ofSizeAndGrace(WINDOW_SIZE, GRACE_PERIOD))
                .aggregate(DelayWindowStats::empty, (key, event, stats) -> stats.add(event),
                        Materialized.with(Serdes.String(), new JsonSerde<>(DelayWindowStats.class).ignoreTypeHeaders()))
                .toStream()
                .filter((window, stats) -> stats.maxDelaySeconds() >= CRITICAL_DELAY_SECONDS
                        || stats.count() >= WARNING_EVENT_COUNT)
                .mapValues((window, stats) -> toAlert(window.key(), window.window().start(), stats))
                .selectKey((window, alert) -> alert.eventId());

        alerts.to(KafkaTopics.ALERTS, Produced.with(Serdes.String(), new JsonSerde<>(DeliveryAlertEvent.class)));
        return alerts;
    }

    private DeliveryAlertEvent toAlert(String sessionDriver, long windowStart, DelayWindowStats stats) {
        AlertSeverity severity = stats.maxDelaySeconds() >= CRITICAL_DELAY_SECONDS
                ? AlertSeverity.CRITICAL : AlertSeverity.WARNING;
        String message = "Driver %s: %d delayed observations in a one-minute window. Max delay = %d s, average delay = %d s."
                .formatted(stats.driverId(), stats.count(), stats.maxDelaySeconds(), stats.averageDelaySeconds());

        return new DeliveryAlertEvent(
                "delay-window-" + sessionDriver + ":" + windowStart,
                DRIVER_DELAY_WINDOW, stats.driverId(), null, message, severity, stats.lastEventTimestamp());
    }
}
