package ru.fitnessclub.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.scheduling.annotation.EnableScheduling;
import ru.fitnessclub.service.FitnessClubService.TrainerView;

import java.time.Duration;

@Configuration
@EnableCaching
@EnableScheduling
public class RedisConfig {
    @Bean
    RedisCacheManager cacheManager(RedisConnectionFactory connection) {
        var serializer = new Jackson2JsonRedisSerializer<>(TrainerView[].class);
        var trainers = RedisCacheConfiguration.defaultCacheConfig()
            .entryTtl(Duration.ofSeconds(60))
            .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(serializer));
        return RedisCacheManager.builder(connection)
            .withCacheConfiguration("trainers", trainers)
            .transactionAware()
            .build();
    }
}
