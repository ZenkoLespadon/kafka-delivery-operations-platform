package com.github.zenkolespadon.delivery.tracking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zenkolespadon.delivery.TrackingApplication;
import com.github.zenkolespadon.delivery.delivery.DeliveryStatus;
import com.github.zenkolespadon.delivery.driver.DriverStatus;
import com.github.zenkolespadon.delivery.event.GeoPoint;
import com.github.zenkolespadon.delivery.event.GpsEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import com.github.zenkolespadon.delivery.parcel.ParcelStatus;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(classes = {TrackingApplication.class, TrackingIntegrationTest.Dependencies.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@DirtiesContext
class TrackingIntegrationTest {
    private static final Duration WAIT = Duration.ofSeconds(25);

    @Autowired private ConfluentKafkaContainer broker;
    @Autowired private KafkaTemplate<String, Object> kafka;
    @Autowired private JdbcClient jdbc;
    @Autowired private StringRedisTemplate cache;
    @Autowired private ObjectMapper json;
    @Autowired private PositionStore positions;

    @Test
    void persistsPostgisPositionAndOnlyMovesLiveStateForCurrentEvent() throws Exception {
        Instant now = Instant.now();
        var run = new Run("ordering", now.minusSeconds(120));
        var current = event("current", run, now, 10, 0);
        var late = event("late", run, now.minusSeconds(10), 9, 0);
        var stale = event("stale", run, now.minusSeconds(45), 8, 0);

        send(current);
        send(current);
        send(late);
        send(stale);

        String dlq = valueFrom(KafkaTopics.DEAD_LETTER, value -> value.contains("\"originalEventId\":\"stale\""));
        assertThat(dlq).contains("out-of-order tolerance");
        assertThat(count(current)).isEqualTo(1);
        assertThat(count(late)).isEqualTo(1);
        assertThat(count(stale)).isZero();
        assertThat(jdbc.sql("SELECT ST_AsText(location) FROM driver_positions WHERE event_id = ?")
                .param(current.eventId()).query(String.class).single()).isEqualTo("POINT(1.444 43.6045)");
        assertThat(live(run).sequenceNumber()).isEqualTo(10);
    }

    @Test
    void loadsOnlyTheRequestedDriverRunDeliveryAndSequenceRange() {
        insertTrailPoint("newer", "trail-driver", "trail-run", "trail-current", 13);
        insertTrailPoint("current", "trail-driver", "trail-run", "trail-current", 12);
        insertTrailPoint("older", "trail-driver", "trail-run", "trail-current", 11);
        insertTrailPoint("previous-delivery", "trail-driver", "trail-run", "trail-previous", 11);
        insertTrailPoint("previous-run", "trail-driver", "trail-old-run", "trail-current", 10);
        insertTrailPoint("other-driver", "trail-other", "trail-run", "trail-current", 10);
        insertTrailPoint("outside-window", "trail-driver", "trail-run", "trail-current", 9);

        assertThat(positions.trail("trail-driver", "trail-run", "trail-current", 10, 12))
                .extracting(TrailPosition::sequenceNumber).containsExactly(11L, 12L);
    }

    @Test
    void repairsProjectionWhenAPersistedEventIsRetriedAndAfterRedisLosesState() throws Exception {
        Instant now = Instant.now();
        var run = new Run("recovery", now.minusSeconds(120));
        var committed = event("committed", run, now, 100, 0);
        positions.persist(committed);

        send(committed);
        await().atMost(WAIT).untilAsserted(() -> assertThat(live(run).sequenceNumber()).isEqualTo(100));
        assertThat(count(committed)).isEqualTo(1);

        cache.delete(List.of(LiveProjectionKeys.DRIVERS, LiveProjectionKeys.VERSIONS, LiveProjectionKeys.RUN));
        await().atMost(WAIT).untilAsserted(() -> assertThat(live(run).sequenceNumber()).isEqualTo(100));

        var restarted = new Run("recovery-restarted", run.start().plusMillis(1));
        var fresh = event("restart", restarted, now.plusSeconds(1), 1, 0, committed.driverId());
        var aheadFromOldRun = event("old-run", run, now.plusSeconds(2), 101, 0, committed.driverId());
        send(fresh);
        send(aheadFromOldRun);

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(count(aheadFromOldRun)).isEqualTo(1);
            assertThat(live(run).simulationRunId()).isEqualTo(restarted.id());
            assertThat(live(run).sequenceNumber()).isEqualTo(1);
        });
    }

    @Test
    void rejectsMalformedGpsWithoutBlockingTheNextRecord() throws Exception {
        Instant now = Instant.now();
        var run = new Run("invalid-gps", now.minusSeconds(120));
        var valid = event("after-invalid", run, now, 1, 0);
        String payload = "{\"malformed-gps-test\":";
        try (var producer = new KafkaProducer<String, String>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            producer.send(new ProducerRecord<>(KafkaTopics.GPS, valid.driverId(), payload)).get(10, TimeUnit.SECONDS);
        }
        send(valid);

        var dead = json.readTree(valueFrom(KafkaTopics.DEAD_LETTER, value -> value.contains("malformed-gps-test")));
        assertThat(dead.path("payload").asText()).isEqualTo(payload);
        assertThat(dead.path("deadLetterId").asText()).startsWith("gps-events-0-");
        assertThat(dead.path("reason").asText()).contains("Invalid GPS JSON");
        await().atMost(WAIT).untilAsserted(() -> assertThat(count(valid)).isEqualTo(1));
    }

    @Test
    void publishesOnlyCurrentDelayObservationsAndStreamsAggregatesThem() throws Exception {
        Instant now = Instant.now();
        Instant minute = now.truncatedTo(ChronoUnit.MINUTES).plusSeconds(10);
        var run = new Run("window", now.minusSeconds(120));
        var one = event("delay-1", run, minute, 1, 50);
        send(one);
        send(one);
        send(event("delay-history-only", run, minute.minusSeconds(1), 0, 900));
        send(event("delay-2", run, minute.plusSeconds(10), 2, 100));
        send(event("delay-3", run, minute.plusSeconds(20), 3, 150));

        String alert = valueFrom(KafkaTopics.ALERTS, value -> value.contains(run.id()));
        var aggregate = json.readTree(alert);
        assertThat(aggregate.path("severity").asText()).isEqualTo("WARNING");
        assertThat(aggregate.path("message").asText())
                .contains("3 delayed observations", "Max delay = 150 s", "average delay = 100 s");
    }

    @Test
    void tracksWhenEachDelayThresholdWasLastCrossed() throws Exception {
        Instant now = Instant.now();
        var run = new Run("delay-recovery", now.minusSeconds(120));

        send(event("critical-start", run, now, 1, 300));
        send(event("critical-recovery", run, now.plusSeconds(1), 2, 60));
        await().atMost(WAIT).untilAsserted(() -> {
            var live = live(run);
            assertThat(live.sequenceNumber()).isEqualTo(2);
            assertThat(live.delayedSince()).isEqualTo(now);
            assertThat(live.criticallyDelayedSince()).isNull();
        });

        send(event("delay-recovered", run, now.plusSeconds(2), 3, 0));
        send(event("critical-again", run, now.plusSeconds(3), 4, 350));
        await().atMost(WAIT).untilAsserted(() -> {
            var live = live(run);
            assertThat(live.sequenceNumber()).isEqualTo(4);
            assertThat(live.delayedSince()).isEqualTo(now.plusSeconds(3));
            assertThat(live.criticallyDelayedSince()).isEqualTo(now.plusSeconds(3));
        });
    }

    private void insertTrailPoint(String id, String driver, String run, String delivery, long sequence) {
        jdbc.sql("""
                INSERT INTO driver_positions (event_id, driver_id, simulation_run_id, delivery_id,
                    location, speed_kmh, status, event_timestamp, produced_at, sequence_number)
                VALUES (?, ?, ?, ?, ST_SetSRID(ST_MakePoint(1.444, 43.6045), 4326), 20,
                    'DRIVING', now(), now(), ?)
                """).params("trail-" + id, driver, run, delivery, sequence).update();
    }

    private void send(GpsEvent event) throws Exception {
        kafka.send(KafkaTopics.GPS, event.driverId(), event).get(10, TimeUnit.SECONDS);
    }

    private int count(GpsEvent event) {
        return jdbc.sql("SELECT count(*) FROM driver_positions WHERE event_id = ?")
                .param(event.eventId()).query(Integer.class).single();
    }

    private DriverLiveState live(Run run) throws Exception {
        Object state = cache.opsForHash().get(LiveProjectionKeys.DRIVERS, "driver-" + run.id());
        assertThat(state).isInstanceOf(String.class);
        return json.readValue((String) state, DriverLiveState.class);
    }

    private String valueFrom(String topic, Predicate<String> matches) {
        try (var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBootstrapServers(),
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.CLIENT_ID_CONFIG, UUID.randomUUID().toString()))) {
            var partition = new TopicPartition(topic, 0);
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            long deadline = System.nanoTime() + WAIT.toNanos();
            while (System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofMillis(200))) {
                    if (matches.test(record.value())) return record.value();
                }
            }
        }
        throw new AssertionError("Expected record not found on " + topic);
    }

    private static GpsEvent event(String id, Run run, Instant time, long sequence, long delay) {
        return event(id, run, time, sequence, delay, "driver-" + run.id());
    }

    private static GpsEvent event(String id, Run run, Instant time, long sequence, long delay, String driverId) {
        var pickup = new GeoPoint(43.6045, 1.444);
        var dropoff = new GeoPoint(43.61, 1.47);
        return new GpsEvent(id, driverId, "delivery-test", "parcel-test", 43.6045, 1.444,
                pickup.lat(), pickup.lng(), dropoff.lat(), dropoff.lng(), pickup, "Test Pickup", dropoff,
                List.of(pickup, dropoff), "OSRM", DeliveryStatus.ASSIGNED, ParcelStatus.ASSIGNED,
                300, 240, delay, 0, delay > 0, 1, 50, 40, 10, 0, 5, 0, 900, 10, 25,
                DriverStatus.DRIVING, time, Instant.now(), sequence, 1, run.id(), run.start());
    }

    record Run(String id, Instant start) {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Dependencies {
        @Bean
        @ServiceConnection
        ConfluentKafkaContainer broker() {
            return new ConfluentKafkaContainer("confluentinc/cp-kafka:7.7.1");
        }

        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgres() {
            return new PostgreSQLContainer<>(
                    DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));
        }

        @Bean
        @ServiceConnection(name = "redis")
        GenericContainer<?> redis() {
            return new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
        }

        @Bean
        KafkaAdmin.NewTopics trackingTestTopics() {
            return new KafkaAdmin.NewTopics(
                    TopicBuilder.name(KafkaTopics.GPS).partitions(1).replicas(1).build(),
                    TopicBuilder.name(KafkaTopics.DEAD_LETTER).partitions(1).replicas(1).build(),
                    TopicBuilder.name(KafkaTopics.VALIDATED_DELAYS).partitions(1).replicas(1).build(),
                    TopicBuilder.name(KafkaTopics.ALERTS).partitions(1).replicas(1).build());
        }
    }
}
