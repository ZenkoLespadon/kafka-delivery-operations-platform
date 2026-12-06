package com.github.zenkolespadon.delivery.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class DriverLiveStateRepository {
    private final HashOperations<String, String, String> states;
    private final ObjectMapper json;

    public DriverLiveStateRepository(StringRedisTemplate redis, ObjectMapper json) {
        this.states = redis.opsForHash();
        this.json = json;
    }

    public List<DriverLiveState> findAll() {
        return states.values(LiveProjectionKeys.DRIVERS).stream().map(this::deserialize).toList();
    }

    public Optional<DriverLiveState> findByDriverId(String driverId) {
        return Optional.ofNullable(states.get(LiveProjectionKeys.DRIVERS, driverId)).map(this::deserialize);
    }

    private DriverLiveState deserialize(String value) {
        try {
            return json.readValue(value, DriverLiveState.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not deserialize driver projection", e);
        }
    }
}
