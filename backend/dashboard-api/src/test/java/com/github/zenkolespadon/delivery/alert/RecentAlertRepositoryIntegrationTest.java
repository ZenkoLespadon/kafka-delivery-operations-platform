package com.github.zenkolespadon.delivery.alert;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zenkolespadon.delivery.event.AlertSeverity;
import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class RecentAlertRepositoryIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    @Test
    void keepsTheNewestVersionOfAnAlertAndAtMostTwentyFiveUniqueAlerts() {
        var connection = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(redis.getHost(), redis.getMappedPort(6379)));
        connection.afterPropertiesSet();
        try {
            var repository = new RecentAlertRepository(new StringRedisTemplate(connection),
                    new ObjectMapper().findAndRegisterModules());
            assertThat(repository.findRecent()).isEmpty();

            IntStream.rangeClosed(1, 26).forEach(i ->
                    repository.save(alert("alert-" + i, i, AlertSeverity.WARNING)));
            repository.save(alert("alert-26", 27, AlertSeverity.CRITICAL));
            repository.save(alert("alert-26", 26, AlertSeverity.WARNING));

            var stored = repository.findRecent();
            assertThat(stored).hasSize(25);
            assertThat(stored.getFirst()).isEqualTo(alert("alert-26", 27, AlertSeverity.CRITICAL));
            assertThat(stored.getLast().eventId()).isEqualTo("alert-2");
        } finally {
            connection.destroy();
        }
    }

    private static DeliveryAlertEvent alert(String id, long time, AlertSeverity severity) {
        return new DeliveryAlertEvent(id, "DRIVER_DELAY_WINDOW", "driver_1", null, "Delayed driver",
                severity, Instant.ofEpochSecond(time));
    }
}
