package com.github.zenkolespadon.delivery.tracking;

import java.time.Instant;

record LivePosition(String driverId, String runVersion, Instant eventTimestamp, long sequence, String json) {
}
