package com.github.zenkolespadon.delivery.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zenkolespadon.delivery.event.GpsEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import com.github.zenkolespadon.delivery.kafka.KafkaActivityService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class GpsEventConsumer {
    private final GpsTrackingService tracking;
    private final DeadLetterEventProducer deadLetters;
    private final KafkaActivityService activity;
    private final ObjectMapper json;

    public GpsEventConsumer(GpsTrackingService tracking, DeadLetterEventProducer deadLetters,
                            KafkaActivityService activity, ObjectMapper json) {
        this.tracking = tracking;
        this.deadLetters = deadLetters;
        this.activity = activity;
        this.json = json;
    }

    @KafkaListener(topics = KafkaTopics.GPS)
    public void consume(ConsumerRecord<String, String> record) {
        GpsEvent event;
        try {
            event = record.value() == null ? null : json.readValue(record.value(), GpsEvent.class);
        } catch (JsonProcessingException e) {
            deadLetters.reject(record, null, "Invalid GPS JSON or field type");
            activity.gpsConsumed(KafkaTopics.GPS);
            return;
        }

        String error = GpsEventPolicy.validationError(record.key(), event, Instant.now());
        if (error != null) {
            deadLetters.reject(record, event == null ? null : event.eventId(), error);
        } else if (!tracking.process(event)) {
            deadLetters.reject(record, event.eventId(), "GPS event is older than the accepted out-of-order tolerance");
        }
        activity.gpsConsumed(KafkaTopics.GPS);
    }
}
