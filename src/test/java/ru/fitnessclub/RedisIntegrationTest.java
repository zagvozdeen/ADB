package ru.fitnessclub;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.fitnessclub.service.FitnessClubService;
import ru.fitnessclub.service.SessionRankingService;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
class RedisIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8.2.3-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", redis::getFirstMappedPort);
    }

    @Autowired MockMvc api;
    @Autowired FitnessClubService service;
    @Autowired EntityManagerFactory factory;
    @Autowired StringRedisTemplate store;
    @Autowired SessionRankingService ranking;

    @Test
    void directoryUsesRedisUntilTrainerIsCreated() throws Exception {
        service.registerTrainer("Анна", "Орлова");
        var stats = factory.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        api.perform(get("/api/trainers")).andExpect(status().isOk());
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        assertThat(store.getExpire("trainers::all")).isBetween(1L, 60L);
        api.perform(get("/api/trainers")).andExpect(status().isOk());
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);

        api.perform(post("/api/trainers").contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"firstName":"Нина","lastName":"Котова"}
                    """))
            .andExpect(status().isCreated());
        assertThat(store.hasKey("trainers::all")).isFalse();
        stats.clear();
        api.perform(get("/api/trainers")).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.lastName == 'Котова')]").isNotEmpty());
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void fourthBookingIsRejectedAndRankingRecovers() throws Exception {
        int trainer = service.registerTrainer("Олег", "Смирнов");
        Instant now = Instant.now();
        int client = service.registerClient("Иван", "Орлов", now, now.plusSeconds(86400));
        int[] ids = new int[4];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = service.scheduleSession(trainer, "Йога", now.plusSeconds(3600L * (i + 1)));
            var result = api.perform(post("/api/sessions/{id}/bookings", ids[i])
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientId\":" + client + "}"));
            if (i < 3) {
                result.andExpect(status().isCreated());
            } else {
                result.andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
            }
        }
        String key = "rate_limit:bookings:client:" + client;
        assertThat(store.opsForValue().get(key)).isEqualTo("3");
        assertThat(store.getExpire(key)).isBetween(1L, 60L);
        assertThat(store.opsForZSet().score("ranking:sessions", String.valueOf(ids[0]))).isEqualTo(1.0);
        store.delete("ranking:sessions");
        ranking.rebuild();
        assertThat(ranking.top(4)).extracting(SessionRankingService.Place::bookings)
            .containsExactly(1L, 1L, 1L, 0L);
        assertThat(ranking.position(ids[3])).isEqualTo(4);
    }
}
