package com.github.zenkolespadon.delivery.tracking;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;

@RestController
class DriverTrailController {
    private final RestClient tracking;
    private final DriverLiveStateService live;

    DriverTrailController(RestClient.Builder builder, @Value("${app.metrics.tracking-url}") String url,
                          DriverLiveStateService live) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.tracking = builder.baseUrl(url).requestFactory(factory).build();
        this.live = live;
    }

    @GetMapping("/api/drivers/{driverId}/trail")
    ResponseEntity<List<TrailPosition>> trail(@PathVariable String driverId, @RequestParam String runId,
                                               @RequestParam String deliveryId, @RequestParam(defaultValue = "0") long from,
                                               @RequestParam long through) {
        if (from < 0 || through < from) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        DriverLiveState current;
        try {
            current = live.findByDriverId(driverId);
        } catch (DriverLiveStateNotFoundException missing) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (!runId.equals(current.simulationRunId()) || !deliveryId.equals(current.deliveryId())
                || "DELIVERED".equals(current.deliveryStatus())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        try {
            var positions = tracking.get().uri("/internal/drivers/{driverId}/trail"
                            + "?runId={runId}&deliveryId={deliveryId}&from={from}&through={through}",
                    driverId, runId, deliveryId, from, Math.min(through, current.sequenceNumber()))
                    .retrieve().body(new ParameterizedTypeReference<List<TrailPosition>>() {});
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(positions);
        } catch (RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Position history unavailable", unavailable);
        }
    }
}
