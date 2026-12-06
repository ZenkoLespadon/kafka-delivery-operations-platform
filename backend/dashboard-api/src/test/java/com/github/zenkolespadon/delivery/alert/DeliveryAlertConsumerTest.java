package com.github.zenkolespadon.delivery.alert;

import com.github.zenkolespadon.delivery.event.AlertSeverity;
import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import com.github.zenkolespadon.delivery.event.KafkaTopics;
import com.github.zenkolespadon.delivery.kafka.KafkaActivityService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class DeliveryAlertConsumerTest {
    private final RecentAlertRepository repository = mock(RecentAlertRepository.class);
    private final KafkaActivityService activity = new KafkaActivityService();
    private final DeliveryAlertConsumer consumer = new DeliveryAlertConsumer(repository, activity);

    @Test
    void doesNotRetryIncompleteAlerts() {
        consumer.consume(new DeliveryAlertEvent("alert-1", "DRIVER_DELAY_WINDOW", "driver_1", null,
                "Delayed driver", AlertSeverity.WARNING, null));

        verifyNoInteractions(repository);
        assertThat(activity.snapshot().deliveryAlertsConsumed()).isZero();
    }

    @Test
    void leavesRedisErrorsToTheKafkaRetryHandlerAndCountsOnlySuccessfulWrites() {
        var alert = new DeliveryAlertEvent("alert-1", "DRIVER_DELAY_WINDOW", "driver_1", null,
                "Delayed driver", AlertSeverity.WARNING, Instant.now());
        doThrow(new RedisConnectionFailureException("Unavailable")).doNothing().when(repository).save(alert);

        assertThatThrownBy(() -> consumer.consume(alert)).isInstanceOf(RedisConnectionFailureException.class);
        assertThat(activity.snapshot().deliveryAlertsConsumed()).isZero();

        consumer.consume(alert);
        assertThat(activity.snapshot().deliveryAlertsConsumed()).isEqualTo(1);
        assertThat(activity.snapshot().recentlyTouchedTopics()).containsExactly(KafkaTopics.ALERTS);
    }
}
