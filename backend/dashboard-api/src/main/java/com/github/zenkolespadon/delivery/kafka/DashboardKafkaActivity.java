package com.github.zenkolespadon.delivery.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

@Service
class DashboardKafkaActivity {
    private static final Logger LOG = LoggerFactory.getLogger(DashboardKafkaActivity.class);
    private static final String PATH = "/internal/kafka/activity";
    private final RestClient client;
    private final KafkaActivityService local;
    private final String simulator;
    private final String tracker;
    private volatile KafkaActivitySnapshot simulatorSnapshot = empty();
    private volatile KafkaActivitySnapshot trackerSnapshot = empty();

    DashboardKafkaActivity(RestClient.Builder builder, KafkaActivityService local,
                           @Value("${app.metrics.simulator-url}") String simulator,
                           @Value("${app.metrics.tracking-url}") String tracker) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(500));
        requestFactory.setReadTimeout(Duration.ofMillis(500));
        this.client = builder.requestFactory(requestFactory).build();
        this.local = local;
        this.simulator = simulator;
        this.tracker = tracker;
    }

    @Scheduled(fixedDelay = 2000)
    void refresh() {
        simulatorSnapshot = fetch(simulator, simulatorSnapshot);
        trackerSnapshot = fetch(tracker, trackerSnapshot);
    }

    KafkaActivitySnapshot snapshot() {
        var produced = simulatorSnapshot;
        var consumed = trackerSnapshot;
        var dashboard = local.snapshot();
        Instant now = Instant.now();
        boolean fresh = consumed.measuredAt().plusSeconds(10).isAfter(now);
        return new KafkaActivitySnapshot(produced.gpsEventsProduced(), consumed.gpsEventsConsumed(),
                produced.deliveryEventsProduced(), produced.etaEventsProduced(), produced.geofenceEventsProduced(),
                dashboard.deliveryAlertsConsumed(), consumed.deadLetterEventsProduced(),
                fresh ? consumed.gpsEventsPerSecond() : 0,
                Stream.of(produced, consumed, dashboard)
                        .filter(snapshot -> snapshot.measuredAt().plusSeconds(10).isAfter(now))
                        .flatMap(snapshot -> snapshot.recentlyTouchedTopics().stream()).distinct().toList(), now);
    }

    private KafkaActivitySnapshot fetch(String base, KafkaActivitySnapshot previous) {
        try {
            var snapshot = client.get().uri(base + PATH).retrieve().body(KafkaActivitySnapshot.class);
            return snapshot == null ? previous : snapshot;
        } catch (RestClientException unavailable) {
            LOG.debug("Kafka metrics endpoint unavailable at {}", base, unavailable);
            return previous;
        }
    }

    private static KafkaActivitySnapshot empty() {
        return new KafkaActivitySnapshot(0, 0, 0, 0, 0, 0, 0, 0, List.of(), Instant.EPOCH);
    }
}
