package com.github.zenkolespadon.delivery.tracking;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
class LiveProjection {
    // Atomically switch to a newer fleet and compare versions before replacing a driver.
    private static final RedisScript<Long> UPDATE = RedisScript.of("""
            local run = redis.call('GET', KEYS[1])
            if run and run > ARGV[1] then return 0 end
            if not run or run < ARGV[1] then
                redis.call('DEL', KEYS[2], KEYS[3])
                redis.call('SET', KEYS[1], ARGV[1])
            end
            local version = redis.call('HGET', KEYS[3], ARGV[2])
            if version and version > ARGV[3] then return 0 end
            redis.call('HSET', KEYS[2], ARGV[2], ARGV[4])
            redis.call('HSET', KEYS[3], ARGV[2], ARGV[3])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final PositionStore positions;

    LiveProjection(StringRedisTemplate redis, PositionStore positions) {
        this.redis = redis;
        this.positions = positions;
    }

    void apply(LivePosition live) {
        String version = String.format(Locale.ROOT, "%020d", live.sequence());
        redis.execute(UPDATE, List.of(LiveProjectionKeys.RUN, LiveProjectionKeys.DRIVERS, LiveProjectionKeys.VERSIONS),
                live.runVersion(), live.driverId(), version, live.json());
    }

    @Scheduled(fixedDelay = 5000)
    void rebuildMissingProjection() {
        for (LivePosition position : positions.latestPositions()) {
            apply(position);
        }
    }
}
