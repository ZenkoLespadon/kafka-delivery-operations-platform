package com.github.zenkolespadon.delivery.alert;


import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/alerts")
public class DeliveryAlertController {

    private final RecentAlertRepository recentAlertRepository;
    private final ActiveDeliveryAlerts activeDeliveryAlerts;

    public DeliveryAlertController(RecentAlertRepository recentAlertRepository, ActiveDeliveryAlerts activeDeliveryAlerts) {
        this.recentAlertRepository = recentAlertRepository;
        this.activeDeliveryAlerts = activeDeliveryAlerts;
    }

    @GetMapping("/recent")
    public List<DeliveryAlertEvent> recentAlerts() {
        return recentAlertRepository.findRecent();
    }

    @GetMapping("/active")
    public List<DeliveryAlertEvent> activeAlerts() {
        return activeDeliveryAlerts.findActive();
    }
}
