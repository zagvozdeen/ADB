package ru.fitnessclub.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
@Profile("!demo")
public class RankingJob {
    private static final Logger log = LoggerFactory.getLogger(RankingJob.class);
    private static final String LOCK = "lock:ranking";
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
        if redis.call('GET', KEYS[1]) == ARGV[1] then
            return redis.call('DEL', KEYS[1])
        end
        return 0
        """, Long.class);

    private final StringRedisTemplate redis;
    private final SessionRankingService ranking;

    public RankingJob(StringRedisTemplate redis, SessionRankingService ranking) {
        this.redis = redis;
        this.ranking = ranking;
    }

    @Scheduled(cron = "0 * * * * *")
    public void refresh() {
        long minute = Instant.now().getEpochSecond() / 60;
        String token = UUID.randomUUID().toString();
        var values = redis.opsForValue();
        if (!Boolean.TRUE.equals(values.setIfAbsent(LOCK, token, Duration.ofSeconds(55)))) {
            log.info("Рейтинг уже пересчитывается другим экземпляром");
            return;
        }
        try {
            String slot = "ranking:run:" + minute;
            if (Boolean.TRUE.equals(values.setIfAbsent(slot, token, Duration.ofMinutes(2)))) {
                ranking.rebuild();
                log.info("Рейтинг пересобран за минуту {}", minute);
            } else {
                log.info("Рейтинг уже пересобран за минуту {}", minute);
            }
        } finally {
            redis.execute(RELEASE, List.of(LOCK), token);
        }
    }
}
