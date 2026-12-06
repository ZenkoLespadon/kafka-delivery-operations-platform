package com.github.zenkolespadon.delivery.streams;

import com.github.zenkolespadon.delivery.event.AlertSeverity;
import com.github.zenkolespadon.delivery.event.DelayObservation;
import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.time.Instant;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class DelayAlertTopologyTest {
    private static final Instant WINDOW = Instant.parse("2026-07-06T10:00:00Z");
    private TopologyTestDriver driver;
    private TestInputTopic<String, DelayObservation> delays;
    private TestOutputTopic<String, DeliveryAlertEvent> alerts;

    @BeforeEach
    void start() {
        var builder = new StreamsBuilder();
        new DelayAlertTopology().build(builder);
        var config = new Properties();
        config.put(StreamsConfig.APPLICATION_ID_CONFIG, "delay-alert-topology-test");
        config.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        config.put(StreamsConfig.STATESTORE_CACHE_MAX_BYTES_CONFIG, 0);
        driver = new TopologyTestDriver(builder.build(), config);
        delays = driver.createInputTopic(KafkaTopics.VALIDATED_DELAYS, Serdes.String().serializer(), new JsonSerializer<>());
        alerts = driver.createOutputTopic(KafkaTopics.ALERTS, Serdes.String().deserializer(),
                new JsonDeserializer<>(DeliveryAlertEvent.class, false));
    }

    @AfterEach
    void stop() {
        if (driver != null) driver.close();
    }

    @Test
    void requiresThreeUniqueObservationsAndUsesStableAlertKey() {
        send("1", "run", 120, 10);
        send("1", "run", 120, 10);
        send("2", "run", 150, 20);
        assertThat(alerts.isEmpty()).isTrue();

        send("3", "run", 180, 30);
        var warning = alerts.readKeyValue();
        assertThat(warning.key).isEqualTo(warning.value.eventId());
        assertThat(warning.value.severity()).isEqualTo(AlertSeverity.WARNING);
        assertThat(warning.value.driverId()).isEqualTo("driver_1");
        assertThat(warning.value.deliveryId()).isNull();
        assertThat(warning.value.message()).contains("3 delayed observations", "average delay = 150 s");

        send("4", "run", 300, 40);
        var escalation = alerts.readKeyValue();
        assertThat(escalation.key).isEqualTo(warning.key);
        assertThat(escalation.value.severity()).isEqualTo(AlertSeverity.CRITICAL);
    }

    @Test
    void keepsSessionsAndTimeWindowsSeparate() {
        send("1", "first-run", 50, 10);
        send("2", "first-run", 50, 20);
        send("3", "other-run", 50, 30);
        send("4", "first-run", 50, 70);
        assertThat(alerts.isEmpty()).isTrue();
    }

    @Test
    void usesEventTimeAndAcceptsLateEventsOnlyWithinTheGracePeriod() {
        send("1", "run", 50, 10);
        send("2", "run", 50, 20);
        send("future", "run", 50, 70);
        send("3", "run", 50, 15);
        var warning = alerts.readValue();
        assertThat(warning.severity()).isEqualTo(AlertSeverity.WARNING);
        assertThat(warning.eventTimestamp()).isEqualTo(WINDOW.plusSeconds(20));

        send("future2", "run", 50, 100);
        send("too-late", "run", 600, 25);
        assertThat(alerts.isEmpty()).isTrue();
    }

    private void send(String id, String run, long secondsLate, long secondsIntoWindow) {
        var event = new DelayObservation(id, run, "driver_1", secondsLate, WINDOW.plusSeconds(secondsIntoWindow));
        delays.pipeInput(event.driverId(), event, WINDOW.plusSeconds(3600));
    }
}
