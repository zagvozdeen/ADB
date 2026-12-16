package ru.fitnessclub.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

@Service
public class SessionActivity {
    private static final String SEARCHES = "searches:recent";
    private static final DefaultRedisScript<Long> APPEND = new DefaultRedisScript<>("""
        redis.call('LPUSH', KEYS[1], ARGV[1])
        redis.call('LTRIM', KEYS[1], 0, 9)
        return redis.call('LLEN', KEYS[1])
        """, Long.class);

    private final StringRedisTemplate redis;

    public SessionActivity(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void recordSearch(String filters) {
        redis.execute(APPEND, List.of(SEARCHES), filters);
    }

    public List<String> recentSearches() {
        return redis.opsForList().range(SEARCHES, 0, 9);
    }

    public void recordView(int id) {
        redis.opsForHash().increment("views:session:" + id, LocalDate.now(ZoneOffset.UTC).toString(), 1);
    }

    public Map<String, String> views(int id) {
        return redis.<String, String>opsForHash().entries("views:session:" + id);
    }
}
