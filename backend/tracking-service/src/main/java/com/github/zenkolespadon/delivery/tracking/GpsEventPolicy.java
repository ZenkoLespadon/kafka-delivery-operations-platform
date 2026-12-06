package com.github.zenkolespadon.delivery.tracking;

import com.github.zenkolespadon.delivery.event.GeoPoint;
import com.github.zenkolespadon.delivery.event.GpsEvent;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;

final class GpsEventPolicy {
    private static final Duration HISTORY_TOLERANCE = Duration.ofSeconds(30);
    private static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(2);
    private static final Pattern SESSION_ID = Pattern.compile("[a-zA-Z0-9_-]{1,80}");

    enum Order { CURRENT, HISTORY_ONLY, STALE }

    private GpsEventPolicy() {
    }

    static String validationError(String key, GpsEvent event, Instant now) {
        if (event == null || invalidId(event.eventId()) || invalidId(event.driverId())) {
            return "eventId and driverId are required";
        }
        if (event.deliveryId() != null && invalidId(event.deliveryId())) {
            return "Invalid deliveryId";
        }
        if (!event.driverId().equals(key)) {
            return "Kafka key must match driverId";
        }
        if (event.lat() == null || event.lng() == null || !validPoint(event.lat(), event.lng())
                || !validPoint(event.routeStartLat(), event.routeStartLng())
                || !validPoint(event.routeEndLat(), event.routeEndLng())
                || (event.pickup() != null && !validPoint(event.pickup()))
                || (event.dropoff() != null && !validPoint(event.dropoff()))
                || (event.routeGeometry() != null && !event.routeGeometry().stream().allMatch(GpsEventPolicy::validPoint))) {
            return "Invalid GPS or route coordinates";
        }
        if (event.status() == null || event.eventTimestamp() == null || event.producedAt() == null) {
            return "status, eventTimestamp and producedAt are required";
        }
        if (!validTimestamp(event.eventTimestamp(), now) || !validTimestamp(event.producedAt(), now)) {
            return "eventTimestamp or producedAt is outside the accepted clock range";
        }
        if (event.sequenceNumber() < 0 || !Double.isFinite(event.speedKmh()) || event.speedKmh() < 0
                || !Double.isFinite(event.progressPercent()) || event.progressPercent() < 0 || event.progressPercent() > 100
                || event.delaySeconds() < 0 || event.currentEtaSeconds() < 0 || event.initialEtaSeconds() < 0) {
            return "Invalid sequence, speed, progress, ETA or delay";
        }
        if (event.schemaVersion() != 0 && event.schemaVersion() != 1) {
            return "Unsupported GPS schema version";
        }
        if (event.schemaVersion() == 1 && (event.simulationRunId() == null
                || !SESSION_ID.matcher(event.simulationRunId()).matches() || event.simulationStartedAt() == null
                || event.simulationStartedAt().isBefore(Instant.EPOCH)
                || event.simulationStartedAt().isAfter(event.eventTimestamp()))) {
            return "Invalid simulation session";
        }
        return null;
    }

    static Order order(GpsEvent event, LivePosition current) {
        if (current == null) return Order.CURRENT;
        int runOrder = runVersion(event).compareTo(current.runVersion());
        if (runOrder > 0) return Order.CURRENT;
        if (runOrder == 0 && event.sequenceNumber() > current.sequence()
                && !event.eventTimestamp().isBefore(current.eventTimestamp())) {
            return Order.CURRENT;
        }
        return event.eventTimestamp().isBefore(current.eventTimestamp().minus(HISTORY_TOLERANCE))
                ? Order.STALE : Order.HISTORY_ONLY;
    }

    static String runId(GpsEvent event) {
        return event.schemaVersion() == 0 ? "legacy" : event.simulationRunId();
    }

    static String runVersion(GpsEvent event) {
        Instant start = event.schemaVersion() == 0 ? Instant.EPOCH : event.simulationStartedAt();
        return timestampVersion(start) + ":" + runId(event);
    }

    static String timestampVersion(Instant instant) {
        return String.format(Locale.ROOT, "%020d:%09d", instant.getEpochSecond(), instant.getNano());
    }

    private static boolean invalidId(String value) {
        return value == null || value.isBlank() || value.length() > 255;
    }

    private static boolean validTimestamp(Instant timestamp, Instant now) {
        return !timestamp.isBefore(Instant.EPOCH) && !timestamp.isAfter(now.plus(CLOCK_TOLERANCE));
    }

    private static boolean validPoint(GeoPoint point) {
        return point != null && validPoint(point.lat(), point.lng());
    }

    private static boolean validPoint(double lat, double lng) {
        return lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }
}
