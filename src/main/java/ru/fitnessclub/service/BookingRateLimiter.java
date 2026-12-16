package ru.fitnessclub.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class BookingRateLimiter {
    private static final DefaultRedisScript<Long> RESERVE = new DefaultRedisScript<>("""
        local key = KEYS[1]
        if redis.call('SET', key, 1, 'NX', 'EX', 60) then return 0 end
        if tonumber(redis.call('GET', key)) >= 3 then
            return math.max(1, redis.call('TTL', key))
        end
        redis.call('INCR', key)
        return 0
        """, Long.class);

    private final StringRedisTemplate redis;

    public BookingRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public long retryAfterSeconds(int clientId) {
        return redis.execute(RESERVE, List.of("rate_limit:bookings:client:" + clientId));
    }
}
