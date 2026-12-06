package com.github.zenkolespadon.delivery.alert;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.zenkolespadon.delivery.event.DeliveryAlertEvent;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class RecentAlertRepository {
    private static final List<String> KEYS = List.of("{dashboard:alerts:v1}:index", "{dashboard:alerts:v1}:payloads");
    private static final RedisScript<Long> UPSERT = RedisScript.of("""
            local score = redis.call('ZSCORE', KEYS[1], ARGV[1])
            if score and tonumber(score) > tonumber(ARGV[2]) then return 0 end
            redis.call('ZADD', KEYS[1], ARGV[2], ARGV[1])
            redis.call('HSET', KEYS[2], ARGV[1], ARGV[3])
            local expired = redis.call('ZRANGE', KEYS[1], 0, -26)
            if #expired > 0 then
                redis.call('ZREM', KEYS[1], unpack(expired))
                redis.call('HDEL', KEYS[2], unpack(expired))
            end
            return 1
            """, Long.class);
    private static final RedisScript<List> RECENT = RedisScript.of("""
            local ids = redis.call('ZREVRANGE', KEYS[1], 0, 24)
            if #ids == 0 then return {} end
            return redis.call('HMGET', KEYS[2], unpack(ids))
            """, List.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public RecentAlertRepository(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void save(DeliveryAlertEvent event) {
        try {
            redis.execute(UPSERT, KEYS, event.eventId(), Long.toString(event.eventTimestamp().toEpochMilli()),
                    json.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize alert", e);
        }
    }

    public List<DeliveryAlertEvent> findRecent() {
        List<?> values = redis.execute(RECENT, KEYS);
        return values == null ? List.of() : values.stream().map(String.class::cast).map(this::deserialize).toList();
    }

    private DeliveryAlertEvent deserialize(String value) {
        try {
            return json.readValue(value, DeliveryAlertEvent.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not deserialize alert", e);
        }
    }
}
