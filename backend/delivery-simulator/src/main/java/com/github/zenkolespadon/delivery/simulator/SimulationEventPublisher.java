package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.event.DeliveryAssignedEvent;
import com.github.zenkolespadon.delivery.event.EtaUpdatedEvent;
import com.github.zenkolespadon.delivery.event.GeofenceEvent;
import com.github.zenkolespadon.delivery.event.GpsEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import com.github.zenkolespadon.delivery.kafka.KafkaActivityService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Consumer;

@Component
class SimulationEventPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(SimulationEventPublisher.class);
    private static final List<String> TOPICS =
            List.of(KafkaTopics.GPS, KafkaTopics.DELIVERY, KafkaTopics.ETA, KafkaTopics.GEOFENCE);
    private final KafkaTemplate<String, Object> kafka;
    private final KafkaActivityService activity;

    SimulationEventPublisher(KafkaTemplate<String, Object> kafka, KafkaActivityService activity) {
        this.kafka = kafka;
        this.activity = activity;
    }

    boolean topicsReady() {
        try {
            return TOPICS.stream().allMatch(topic -> !kafka.partitionsFor(topic).isEmpty());
        } catch (org.apache.kafka.common.KafkaException | KafkaException unavailable) {
            LOG.debug("Waiting for Kafka topic metadata: {}", unavailable.toString());
            return false;
        }
    }

    void gps(GpsEvent event) {
        send(KafkaTopics.GPS, event.driverId(), event, activity::gpsProduced);
    }

    void assigned(DeliveryAssignedEvent event) {
        send(KafkaTopics.DELIVERY, event.deliveryId(), event, activity::deliveryProduced);
    }

    void eta(EtaUpdatedEvent event) {
        send(KafkaTopics.ETA, event.deliveryId(), event, activity::etaProduced);
    }

    void geofence(GeofenceEvent event) {
        send(KafkaTopics.GEOFENCE, event.deliveryId(), event, activity::geofenceProduced);
    }

    private void send(String topic, String key, Object event, Consumer<String> onDelivered) {
        try {
            kafka.send(topic, key, event).whenComplete((result, failure) -> {
                if (failure == null) onDelivered.accept(topic);
                else LOG.warn("Kafka did not acknowledge {} for {}: {}", topic, key, failure.toString());
            });
        } catch (KafkaException failure) {
            LOG.warn("Kafka could not enqueue {} for {}: {}", topic, key, failure.toString());
        }
    }
}
