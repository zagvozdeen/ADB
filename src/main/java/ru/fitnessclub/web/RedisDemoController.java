package ru.fitnessclub.web;

import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.fitnessclub.service.BookingRateLimiter;
import ru.fitnessclub.service.FitnessClubService;
import ru.fitnessclub.service.SessionActivity;
import ru.fitnessclub.service.SessionRankingService;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api")
public class RedisDemoController {
    private final FitnessClubService service;
    private final BookingRateLimiter limiter;
    private final SessionRankingService ranking;
    private final SessionActivity activity;

    public RedisDemoController(FitnessClubService service, BookingRateLimiter limiter,
                               SessionRankingService ranking, SessionActivity activity) {
        this.service = service;
        this.limiter = limiter;
        this.ranking = ranking;
        this.activity = activity;
    }

    @GetMapping("/trainers")
    public FitnessClubService.TrainerView[] trainers() {
        return service.findTrainers();
    }

    @PostMapping("/trainers")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Integer> createTrainer(@Valid @RequestBody TrainerRequest request) {
        return Map.of("id", service.registerTrainer(request.firstName(), request.lastName()));
    }

    @PostMapping("/sessions/{sessionId}/bookings")
    public ResponseEntity<?> book(@PathVariable int sessionId, @Valid @RequestBody BookingRequest request) {
        long retryAfter = limiter.retryAfterSeconds(request.clientId());
        if (retryAfter > 0) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(retryAfter))
                .body(Map.of("message", "Лимит — три попытки записи за минуту", "retryAfter", retryAfter));
        }
        try {
            int id = service.bookSession(request.clientId(), sessionId);
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
        } catch (DataIntegrityViolationException duplicate) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Клиент уже записан"));
        }
    }

    @GetMapping("/rankings/sessions")
    public List<SessionRankingService.Place> top(@RequestParam(defaultValue = "5") @Positive int limit) {
        return ranking.top(limit);
    }

    @GetMapping("/rankings/sessions/{id}")
    public Map<String, Object> position(@PathVariable int id) {
        return Map.of("sessionId", id, "title", service.findSession(id).title(), "position", ranking.position(id));
    }

    @GetMapping("/sessions/{id}")
    public FitnessClubService.SessionView session(@PathVariable int id) {
        var session = service.findSession(id);
        activity.recordView(id);
        return session;
    }

    @GetMapping("/sessions/{id}/views")
    public Map<String, String> views(@PathVariable int id) {
        return activity.views(id);
    }

    @GetMapping("/searches/recent")
    public List<String> recentSearches() {
        return activity.recentSearches();
    }

    @GetMapping("/favorites")
    @SuppressWarnings("unchecked")
    public Set<Integer> favorites(HttpSession session) {
        var ids = (Set<Integer>) session.getAttribute("favorites");
        return ids == null ? Set.of() : ids;
    }

    @PutMapping("/favorites/{id}")
    public Set<Integer> addFavorite(@PathVariable int id, HttpSession session) {
        service.findSession(id);
        var ids = new LinkedHashSet<>(favorites(session));
        ids.add(id);
        session.setAttribute("favorites", ids);
        return ids;
    }

    @ExceptionHandler(EntityNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> notFound(EntityNotFoundException error) {
        return Map.of("message", error.getMessage());
    }

    public record TrainerRequest(@NotBlank @Size(max = 255) String firstName,
                                 @NotBlank @Size(max = 255) String lastName) {
    }

    public record BookingRequest(@Positive int clientId) {
    }
}
