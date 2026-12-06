package com.github.zenkolespadon.delivery.alert;

import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import com.github.zenkolespadon.delivery.tracking.DriverLiveState;
import com.github.zenkolespadon.delivery.tracking.DriverLiveStateRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class ActiveDeliveryAlerts {
    private final RecentAlertRepository alerts;
    private final DriverLiveStateRepository drivers;

    ActiveDeliveryAlerts(RecentAlertRepository alerts, DriverLiveStateRepository drivers) {
        this.alerts = alerts;
        this.drivers = drivers;
    }

    List<DeliveryAlertEvent> findActive() {
        var recent = alerts.findRecent();
        if (recent.isEmpty()) return recent;

        var liveDrivers = drivers.findAll().stream()
                .collect(Collectors.toMap(DriverLiveState::driverId, Function.identity()));
        return recent.stream()
                .filter(alert -> isActive(alert, liveDrivers.get(alert.driverId())))
                .toList();
    }

    private boolean isActive(DeliveryAlertEvent alert, DriverLiveState driver) {
        if (!DeliveryAlertEvent.DRIVER_DELAY_WINDOW.equals(alert.alertType())) return true;
        if (driver == null || alert.eventTimestamp().isAfter(driver.eventTimestamp())) return false;

        Instant activeSince = switch (alert.severity()) {
            case WARNING -> driver.delayedSince();
            case CRITICAL -> driver.criticallyDelayedSince();
            case INFO -> null;
        };
        return activeSince != null && !alert.eventTimestamp().isBefore(activeSince);
    }
}
