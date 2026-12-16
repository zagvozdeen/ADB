package ru.fitnessclub.service;

import jakarta.persistence.EntityNotFoundException;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import ru.fitnessclub.domain.TrainingSession;
import ru.fitnessclub.repository.TrainingSessionRepository;
import ru.fitnessclub.service.FitnessClubService.SessionBooked;
import ru.fitnessclub.service.FitnessClubService.SessionScheduled;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class SessionRankingService {
    private static final String RANKING = "ranking:sessions";
    private static final String REVISION = "ranking:revision";
    private static final DefaultRedisScript<Long> UPDATE = new DefaultRedisScript<>("""
        redis.call('INCR', KEYS[2])
        return redis.call('ZADD', KEYS[1], 'GT', ARGV[1], ARGV[2])
        """, Long.class);
    private static final DefaultRedisScript<Long> REPLACE = new DefaultRedisScript<>("""
        if (redis.call('GET', KEYS[2]) or '0') ~= ARGV[1] then return 0 end
        redis.call('DEL', KEYS[1])
        for i = 2, #ARGV, 2 do redis.call('ZADD', KEYS[1], ARGV[i], ARGV[i+1]) end
        redis.call('INCR', KEYS[2])
        return 1
        """, Long.class);

    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;
    private final TrainingSessionRepository sessions;

    public SessionRankingService(StringRedisTemplate redis, JdbcTemplate jdbc, TrainingSessionRepository sessions) {
        this.redis = redis;
        this.jdbc = jdbc;
        this.sessions = sessions;
    }

    @TransactionalEventListener
    public void onScheduled(SessionScheduled event) {
        update(event.sessionId(), 0);
    }

    @TransactionalEventListener
    public void onBooked(SessionBooked event) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM bookings WHERE session_id = ?",
            Long.class, event.sessionId());
        update(event.sessionId(), count);
    }

    private void update(int sessionId, long count) {
        redis.execute(UPDATE, List.of(RANKING, REVISION), Long.toString(count), Integer.toString(sessionId));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void rebuild() {
        for (int attempt = 0; attempt < 3; attempt++) {
            var args = new ArrayList<String>();
            String revision = redis.opsForValue().get(REVISION);
            args.add(revision == null ? "0" : revision);
            jdbc.query("""
                SELECT s.id, count(b.id) AS score
                FROM training_sessions s LEFT JOIN bookings b ON b.session_id = s.id
                GROUP BY s.id
                """, row -> {
                    args.add(row.getString("score"));
                    args.add(row.getString("id"));
                });
            if (redis.execute(REPLACE, List.of(RANKING, REVISION), args.toArray()) == 1) {
                return;
            }
        }
        throw new IllegalStateException("Рейтинг изменился во время пересборки");
    }

    @Transactional(readOnly = true)
    public List<Place> top(int limit) {
        var scores = redis.opsForZSet().reverseRangeWithScores(RANKING, 0, limit - 1);
        var ids = scores.stream().map(score -> Integer.valueOf(score.getValue())).toList();
        var titles = sessions.findAllById(ids).stream()
            .collect(Collectors.toMap(TrainingSession::getId, TrainingSession::getTitle));
        List<Place> result = new ArrayList<>();
        for (var score : scores) {
            int id = Integer.parseInt(score.getValue());
            result.add(new Place(result.size() + 1, id, titles.get(id), score.getScore().longValue()));
        }
        return result;
    }

    public long position(int sessionId) {
        Long rank = redis.opsForZSet().reverseRank(RANKING, Integer.toString(sessionId));
        if (rank == null) {
            throw new EntityNotFoundException("Занятие отсутствует в рейтинге");
        }
        return rank + 1;
    }

    public record Place(int position, int sessionId, String title, long bookings) {
    }
}
