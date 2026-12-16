package ru.fitnessclub.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import ru.fitnessclub.service.FitnessClubService.SessionScheduled;
import ru.fitnessclub.service.FitnessClubService.TrainerSchedule;

import java.time.Duration;

@Service
public class ScheduleCache {
    private final FitnessClubService service;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public ScheduleCache(FitnessClubService service, StringRedisTemplate redis, ObjectMapper mapper) {
        this.service = service;
        this.redis = redis;
        this.mapper = mapper;
    }

    public TrainerSchedule get(int trainerId) {
        String key = "schedule:" + trainerId;
        String json = redis.opsForValue().get(key);
        if (json != null) {
            try {
                return mapper.readValue(json, TrainerSchedule.class);
            } catch (JsonProcessingException invalidEntry) {
                redis.delete(key);
            }
        }
        TrainerSchedule schedule = service.findTrainerSchedule(trainerId);
        try {
            redis.opsForValue().set(key, mapper.writeValueAsString(schedule), Duration.ofSeconds(60));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Ошибка сериализации расписания", error);
        }
        return schedule;
    }

    @TransactionalEventListener
    public void invalidate(SessionScheduled event) {
        redis.delete("schedule:" + event.trainerId());
    }
}
