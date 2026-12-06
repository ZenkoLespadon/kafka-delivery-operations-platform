package com.github.zenkolespadon.delivery.tracking;

import com.github.zenkolespadon.delivery.event.DeadLetterEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import com.github.zenkolespadon.delivery.kafka.KafkaActivityService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class DeadLetterEventProducer {
    private final KafkaTemplate<String, Object> kafka;
    private final KafkaActivityService activity;

    public DeadLetterEventProducer(KafkaTemplate<String, Object> kafka, KafkaActivityService activity) {
        this.kafka = kafka;
        this.activity = activity;
    }

    public void reject(ConsumerRecord<String, String> record, String eventId, String reason) {
        String sourceId = "%s-%d-%d".formatted(record.topic(), record.partition(), record.offset());
        var rejection = new DeadLetterEvent(sourceId, eventId, "GpsEvent", reason, record.value(), Instant.now());
        kafka.send(KafkaTopics.DEAD_LETTER, sourceId, rejection).join();
        activity.deadLetterProduced(KafkaTopics.DEAD_LETTER);
    }
}