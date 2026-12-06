package com.github.zenkolespadon.delivery.alert;

import com.github.zenkolespadon.delivery.event.AlertSeverity;
import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import com.github.zenkolespadon.delivery.tracking.DriverLiveState;
import com.github.zenkolespadon.delivery.tracking.DriverLiveStateRepository;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ActiveDeliveryAlertsTest {
    private static final Instant START = Instant.parse("2026-07-06T10:00:00Z");
    private final RecentAlertRepository recent = mock(RecentAlertRepository.class);
    private final DriverLiveStateRepository drivers = mock(DriverLiveStateRepository.class);
    private final ActiveDeliveryAlerts alerts = new ActiveDeliveryAlerts(recent, drivers);
    private final DriverLiveState driver = mock(DriverLiveState.class);

    @Test
    void broadcastsAnEmptyListAfterRecoveryEvenWhenTheStoredAlertHasNotChanged() {
        var critical = alert(AlertSeverity.CRITICAL, START);
        var messaging = mock(SimpMessagingTemplate.class);
        var broadcaster = new ActiveAlertsBroadcaster(alerts, messaging);
        when(recent.findRecent()).thenReturn(List.of(critical));
        when(drivers.findAll()).thenReturn(List.of(driver));
        when(driver.driverId()).thenReturn("driver_1");
        when(driver.eventTimestamp()).thenReturn(START, START.plusSeconds(1));
        when(driver.criticallyDelayedSince()).thenReturn(START, (Instant) null);

        broadcaster.broadcast();
        broadcaster.broadcast();

        verify(messaging).convertAndSend("/topic/kafka/alerts", List.of(critical));
        verify(messaging).convertAndSend("/topic/kafka/alerts", List.of());
    }

    @Test
    void onlyShowsAlertsFromTheCurrentDelayAtTheirOwnSeverity() {
        var oldWarning = alert(AlertSeverity.WARNING, START);
        var newWarning = alert(AlertSeverity.WARNING, START.plusSeconds(3));
        var oldCritical = alert(AlertSeverity.CRITICAL, START.plusSeconds(1));
        when(recent.findRecent()).thenReturn(List.of(newWarning, oldCritical, oldWarning));
        when(drivers.findAll()).thenReturn(List.of(driver));
        when(driver.driverId()).thenReturn("driver_1");
        when(driver.eventTimestamp()).thenReturn(START.plusSeconds(4));
        when(driver.delayedSince()).thenReturn(START.plusSeconds(2));
        when(driver.criticallyDelayedSince()).thenReturn(START.plusSeconds(4));

        assertThat(alerts.findActive()).containsExactly(newWarning);
    }

    private DeliveryAlertEvent alert(AlertSeverity severity, Instant timestamp) {
        return new DeliveryAlertEvent(timestamp.toString(), DeliveryAlertEvent.DRIVER_DELAY_WINDOW,
                "driver_1", null, "Delayed driver", severity, timestamp);
    }
}
