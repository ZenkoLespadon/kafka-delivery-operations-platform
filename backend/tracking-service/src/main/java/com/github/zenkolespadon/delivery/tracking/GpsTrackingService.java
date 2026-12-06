package com.github.zenkolespadon.delivery.tracking;

import com.github.zenkolespadon.delivery.event.GpsEvent;
import org.springframework.stereotype.Service;

@Service
public class GpsTrackingService {
    private final PositionStore positions;
    private final LiveProjection projection;

    public GpsTrackingService(PositionStore positions, LiveProjection projection) {
        this.positions = positions;
        this.projection = projection;
    }

    public boolean process(GpsEvent event) {
        var result = positions.persist(event);
        if (result.stale()) {
            return false;
        }
        // persist() returns after commit. A Kafka retry can repair an interrupted projection.
        if (result.position() != null) {
            projection.apply(result.position());
        }
        return true;
    }
}
