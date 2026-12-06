package com.github.zenkolespadon.delivery.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zenkolespadon.delivery.event.DelayObservation;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DelayOutboxPublisher {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final KafkaTemplate<String, Object> kafka;

    public DelayOutboxPublisher(JdbcClient jdbc, ObjectMapper json, KafkaTemplate<String, Object> kafka) {
        this.jdbc = jdbc;
        this.json = json;
        this.kafka = kafka;
    }

    @Scheduled(fixedDelay = 500)
    @Transactional(rollbackFor = JsonProcessingException.class)
    public void publishPending() throws JsonProcessingException {
        var pending = jdbc.sql("""
                SELECT id, driver_id, payload FROM gps_delay_outbox
                ORDER BY id LIMIT 100 FOR UPDATE SKIP LOCKED
                """).query((row, index) -> new Pending(row.getLong(1), row.getString(2), row.getString(3))).list();
        for (Pending row : pending) {
            var event = json.readValue(row.payload(), DelayObservation.class);
            kafka.send(KafkaTopics.VALIDATED_DELAYS, row.driverId(), event).join();
            jdbc.sql("DELETE FROM gps_delay_outbox WHERE id = ?").param(row.id()).update();
        }
    }

    private record Pending(long id, String driverId, String payload) {
    }
}
