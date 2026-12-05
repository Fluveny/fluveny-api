package com.fluveny.fluveny_backend.metrics;

import com.fluveny.fluveny_backend.metrics.infrastructure.EventQueries;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventQueries.Completions;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventQueries.Start;
import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Os indicadores de conteúdo (história 5.2, FR-31, AD-14): por {@code activityKey} de uma Unidade,
 * agregações só sobre {@code events}, de todas as versões e sem período. Nunca lê outra coleção nem
 * devolve identificador.
 */
@Service
public class ContentReports {

    /** Há quanto tempo, no mínimo, a última Atividade iniciada conta como abandono. */
    static final Duration ABANDONMENT = Duration.ofDays(7);

    private final EventQueries events;

    private final Clock clock;

    ContentReports(EventQueries events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    /**
     * Os números da Unidade.
     *
     * @throws ApiException {@code 400 VALIDATION_FAILED} com {@code unitKey} vazio
     */
    public ContentIndicators indicators(String unitKey) {
        if (unitKey == null || unitKey.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_FAILED",
                    "Informe a Unidade.",
                    Map.of(
                            "errors",
                            List.of(Map.of("field", "unitKey", "message", "Informe a Unidade."))));
        }
        Map<String, Set<String>> starters = this.events.startersByActivity(unitKey);
        Map<String, Completions> completions = this.events.completionsByActivity(unitKey);
        Map<String, Long> abandoned = abandoned(unitKey, starters);

        Set<String> keys = new TreeSet<>(starters.keySet());
        keys.addAll(completions.keySet());
        List<ContentIndicators.Activity> activities = new ArrayList<>();
        for (String activityKey : keys) {
            long started = starters.getOrDefault(activityKey, Set.of()).size();
            Completions done =
                    completions.getOrDefault(activityKey, new Completions(null, 0, 0, 0, 0, 0, 0));
            activities.add(
                    new ContentIndicators.Activity(
                            activityKey,
                            done.activityType(),
                            started,
                            done.firsts(),
                            UsageReports.ratio(done.resultPctSum(), done.graded()),
                            UsageReports.pct(done.gradedBelow100(), done.graded()),
                            UsageReports.pct(abandoned.getOrDefault(activityKey, 0L), started),
                            UsageReports.pct(done.extraHelp(), done.firsts()),
                            UsageReports.SPEECH.equals(done.activityType())
                                    ? UsageReports.pct(done.skipped(), done.firsts())
                                    : null));
        }
        return new ContentIndicators(unitKey, activities);
    }

    /**
     * Por {@code activityKey}, os Alunos cuja última {@code ACTIVITY_STARTED} (em qualquer Unidade)
     * é dela, há {@link #ABANDONMENT} ou mais, sem {@code ACTIVITY_COMPLETED} dela depois.
     */
    private Map<String, Long> abandoned(String unitKey, Map<String, Set<String>> starters) {
        Set<String> students = new HashSet<>();
        starters.values().forEach(students::addAll);
        if (students.isEmpty()) {
            return Map.of();
        }
        Instant cutoff = this.clock.instant().minus(ABANDONMENT);
        Map<String, Start> candidates = new HashMap<>();
        this.events
                .lastStarts(students)
                .forEach((metricsId, start) -> {
                    if (unitKey.equals(start.unitKey()) && !start.at().isAfter(cutoff)) {
                        candidates.put(metricsId, start);
                    }
                });
        if (candidates.isEmpty()) {
            return Map.of();
        }
        Map<String, Map<String, Instant>> completed =
                this.events.lastCompletions(unitKey, candidates.keySet());
        Map<String, Long> abandoned = new HashMap<>();
        candidates.forEach((metricsId, start) -> {
            Instant last = completed.getOrDefault(metricsId, Map.of()).get(start.activityKey());
            if (last == null || !last.isAfter(start.at())) {
                abandoned.merge(start.activityKey(), 1L, Long::sum);
            }
        });
        return abandoned;
    }
}
