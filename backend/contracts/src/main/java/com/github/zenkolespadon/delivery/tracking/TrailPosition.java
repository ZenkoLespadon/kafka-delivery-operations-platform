package com.github.zenkolespadon.delivery.tracking;

import java.time.Instant;

public record TrailPosition(long sequenceNumber, Instant eventTimestamp, double lat, double lng) {
}
