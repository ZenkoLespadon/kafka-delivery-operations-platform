package com.github.zenkolespadon.delivery.alert;

import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
class RecentAlertsBroadcaster {
    private final RecentAlertRepository repository;
    private final SimpMessagingTemplate messaging;
    private List<DeliveryAlertEvent> previous = List.of();

    RecentAlertsBroadcaster(RecentAlertRepository repository, SimpMessagingTemplate messaging) {
        this.repository = repository;
        this.messaging = messaging;
    }

    @Scheduled(fixedDelay = 2000)
    void broadcast() {
        var current = repository.findRecent();
        if (!previous.equals(current)) {
            messaging.convertAndSend("/topic/kafka/alerts", current);
            previous = current;
        }
    }
}
