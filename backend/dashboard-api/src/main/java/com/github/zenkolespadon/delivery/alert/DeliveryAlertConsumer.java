package com.github.zenkolespadon.delivery.alert;


import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import com.github.zenkolespadon.delivery.kafka.KafkaActivityService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class DeliveryAlertConsumer {
    private static final Logger LOG = LoggerFactory.getLogger(DeliveryAlertConsumer.class);

    private final RecentAlertRepository recentAlertRepository;
    private final KafkaActivityService kafkaActivityService;

    public DeliveryAlertConsumer(
            RecentAlertRepository recentAlertRepository,
            KafkaActivityService kafkaActivityService
    ) {
        this.recentAlertRepository = recentAlertRepository;
        this.kafkaActivityService = kafkaActivityService;
    }

    @KafkaListener(topics = KafkaTopics.ALERTS)
    public void consume(DeliveryAlertEvent event) {
        if (event == null || event.eventId() == null || event.eventId().isBlank()
                || event.eventTimestamp() == null || event.severity() == null) {
            LOG.warn("Ignoring malformed alert on {}", KafkaTopics.ALERTS);
            return;
        }
        recentAlertRepository.save(event);
        kafkaActivityService.deliveryAlertConsumed(KafkaTopics.ALERTS);
    }
}
