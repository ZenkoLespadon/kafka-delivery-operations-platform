package com.github.zenkolespadon.delivery.alert;

import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
class ActiveAlertsBroadcaster {
    private final ActiveDeliveryAlerts alerts;
    private final SimpMessagingTemplate messaging;
    private List<DeliveryAlertEvent> previous = List.of();

    ActiveAlertsBroadcaster(ActiveDeliveryAlerts alerts, SimpMessagingTemplate messaging) {
        this.alerts = alerts;
        this.messaging = messaging;
    }

    @Scheduled(fixedDelay = 2000)
    void broadcast() {
        var current = alerts.findActive();
        if (!previous.equals(current)) {
            messaging.convertAndSend("/topic/kafka/alerts", current);
            previous = current;
        }
    }
}
