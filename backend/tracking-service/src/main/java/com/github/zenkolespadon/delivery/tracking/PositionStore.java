package com.github.zenkolespadon.delivery.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zenkolespadon.delivery.event.DelayObservation;
import com.github.zenkolespadon.delivery.event.GpsEvent;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class PositionStore {
    private static final int TRAIL_LIMIT = 1_000;
    private static final RowMapper<LivePosition> CURSOR = (row, index) -> new LivePosition(
            row.getString("driver_id"), row.getString("run_version"),
            row.getObject("event_timestamp", OffsetDateTime.class).toInstant(),
            row.getLong("sequence_number"), row.getString("live_state"));

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public PositionStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public Result persist(GpsEvent event) {
        // The row lock also serializes work during a consumer rebalance.
        jdbc.sql("INSERT INTO tracking_driver_cursor (driver_id) VALUES (?) ON CONFLICT DO NOTHING")
                .param(event.driverId()).update();
        LivePosition current = jdbc.sql("""
                SELECT * FROM tracking_driver_cursor WHERE driver_id = ? FOR UPDATE
                """).param(event.driverId()).query((ResultSetExtractor<Optional<LivePosition>>) row ->
                        row.next() && row.getString("live_state") != null
                                ? Optional.of(CURSOR.mapRow(row, 0)) : Optional.empty()).orElse(null);
        var order = GpsEventPolicy.order(event, current);

        if (order == GpsEventPolicy.Order.STALE) {
            boolean alreadyStored = jdbc.sql("SELECT EXISTS (SELECT 1 FROM driver_positions WHERE event_id = ?)")
                    .param(event.eventId()).query(Boolean.class).single();
            return alreadyStored ? new Result(current, false) : new Result(null, true);
        }
        if (!insertPosition(event)) {
            return new Result(current, false);
        }

        if (order == GpsEventPolicy.Order.CURRENT) {
            current = updateCursor(event, current);
            if (event.delaySeconds() > 0) {
                var observation = new DelayObservation(event.eventId(), GpsEventPolicy.runId(event), event.driverId(),
                        event.delaySeconds(), event.eventTimestamp());
                jdbc.sql("INSERT INTO gps_delay_outbox (driver_id, payload) VALUES (?, ?)")
                        .params(event.driverId(), serialize(observation)).update();
            }
        }
        return new Result(current, false);
    }

    List<LivePosition> latestPositions() {
        return jdbc.sql("""
                SELECT * FROM tracking_driver_cursor
                WHERE run_version = (SELECT max(run_version) FROM tracking_driver_cursor)
                """).query(CURSOR).list();
    }

    List<TrailPosition> trail(String driverId, String runId, String deliveryId, long from, long through) {
        return jdbc.sql("""
                SELECT DISTINCT ON (sequence_number)
                    sequence_number, event_timestamp, ST_Y(location) AS lat, ST_X(location) AS lng
                FROM driver_positions
                WHERE driver_id = :driver AND simulation_run_id = :run AND delivery_id = :delivery
                  AND sequence_number BETWEEN :first AND :through
                ORDER BY sequence_number, id
                """).param("driver", driverId).param("run", runId).param("delivery", deliveryId)
                .param("first", Math.max(from, through - (TRAIL_LIMIT - 1L))).param("through", through)
                .query((row, index) -> new TrailPosition(row.getLong("sequence_number"),
                        row.getObject("event_timestamp", OffsetDateTime.class).toInstant(),
                        row.getDouble("lat"), row.getDouble("lng"))).list();
    }

    private boolean insertPosition(GpsEvent event) {
        return jdbc.sql("""
                INSERT INTO driver_positions (event_id, driver_id, delivery_id, location, speed_kmh, status,
                                              event_timestamp, produced_at, sequence_number, simulation_run_id)
                VALUES (:eventId, :driverId, :deliveryId, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326),
                        :speed, :status, :eventTime, :producedAt, :sequence, :runId)
                ON CONFLICT (event_id) DO NOTHING
                """)
                .param("eventId", event.eventId()).param("driverId", event.driverId())
                .param("deliveryId", event.deliveryId()).param("lng", event.lng()).param("lat", event.lat())
                .param("speed", event.speedKmh()).param("status", event.status().name())
                .param("eventTime", Timestamp.from(event.eventTimestamp()))
                .param("producedAt", Timestamp.from(event.producedAt())).param("sequence", event.sequenceNumber())
                .param("runId", GpsEventPolicy.runId(event)).update() == 1;
    }

    private LivePosition updateCursor(GpsEvent event, LivePosition current) {
        DriverLiveState previous = null;
        if (current != null) {
            try {
                previous = json.readValue(current.json(), DriverLiveState.class);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Could not deserialize tracking state", e);
            }
        }
        var position = new LivePosition(event.driverId(), GpsEventPolicy.runVersion(event), event.eventTimestamp(),
                event.sequenceNumber(), serialize(ProjectedDriverState.from(event, previous)));
        jdbc.sql("""
                UPDATE tracking_driver_cursor SET run_version = ?, event_timestamp = ?, sequence_number = ?, live_state = ?
                WHERE driver_id = ?
                """).params(position.runVersion(), Timestamp.from(position.eventTimestamp()),
                        position.sequence(), position.json(), position.driverId()).update();
        return position;
    }

    private String serialize(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize tracking state", e);
        }
    }

    public record Result(LivePosition position, boolean stale) {
    }
}
