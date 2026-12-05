package com.fluveny.fluveny_backend.metrics;

import com.fluveny.fluveny_backend.metrics.infrastructure.EventQueries;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventQueries.DaysPerStudent;
import com.fluveny.fluveny_backend.metrics.infrastructure.EventQueries.Occurrence;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Os indicadores de uso (história 5.1, FR-33, FR-34, AD-14): agregações só sobre {@code events},
 * por período em dias de São Paulo, e a planilha CSV com os mesmos números. Nunca lê outra coleção
 * nem devolve identificador.
 */
@Service
public class UsageReports {

    /** Os dias da janela de Alunos ativos, contando o último dia do período. */
    static final int ACTIVE_DAYS = 7;

    /** A janela da SM-1, a partir do cadastro. */
    static final Duration SM1_WINDOW = Duration.ofDays(30);

    /** Os dias da SM-4, a partir do dia do cadastro (São Paulo), contando ele. */
    static final int SM4_DAYS = 7;

    static final String SPEECH = "speech";

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final EventQueries events;

    private final Clock clock;

    UsageReports(EventQueries events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    /**
     * O período validado.
     *
     * @throws com.fluveny.fluveny_backend.platform.web.ApiException {@code 400 VALIDATION_FAILED}
     */
    public UsagePeriod period(LocalDate from, LocalDate to) {
        return UsagePeriod.of(from, to, this.clock);
    }

    /** Os números do período. */
    public UsageIndicators indicators(UsagePeriod period) {
        Instant start = period.start();
        Instant end = period.end();

        long students = this.events.count(EventType.STUDENT_REGISTERED, start, end, Map.of());
        long fromVisitor =
                this.events.count(
                        EventType.STUDENT_REGISTERED, start, end, Map.of("fromVisitor", true));
        long sessions = this.events.count(EventType.VISITOR_SESSION_STARTED, start, end, Map.of());
        long stage1Visitors =
                this.events.countDistinct(EventType.STAGE_COMPLETED, start, end, "deviceId");

        LocalDate activeFrom = period.to().minusDays(ACTIVE_DAYS - 1L);
        long active =
                this.events.countDistinct(
                        EventType.ACTIVITY_COMPLETED,
                        UsagePeriod.startOf(activeFrom),
                        end,
                        "metricsId");
        long stageCompletions =
                this.events.countHaving(EventType.STAGE_COMPLETED, start, end, "metricsId");
        long unitCompletions = this.events.count(EventType.UNIT_COMPLETED, start, end, Map.of());
        DaysPerStudent days =
                this.events.daysPerStudent(
                        EventType.ACTIVITY_COMPLETED, start, end, UsagePeriod.ZONE);

        long answered =
                this.events.count(
                        EventType.ACTIVITY_COMPLETED,
                        start,
                        end,
                        Map.of("activityType", SPEECH, "outcome", "GRADED"));
        long skipped =
                this.events.count(
                        EventType.ACTIVITY_COMPLETED,
                        start,
                        end,
                        Map.of("activityType", SPEECH, "outcome", "SKIPPED"));

        List<UsageIndicators.ScoreCount> confidence =
                scores(this.events.histogram(EventType.SURVEY_ANSWERED, start, end, "confidence"));
        List<UsageIndicators.ScoreCount> overall =
                scores(this.events.histogram(EventType.SURVEY_ANSWERED, start, end, "overall"));
        long responses = total(confidence);
        long confident = confidence.get(3).count() + confidence.get(4).count();

        List<Occurrence> cohort = this.events.registrations(start, end);
        Set<String> cohortIds = new HashSet<>();
        cohort.forEach(r -> cohortIds.add(r.metricsId()));

        return new UsageIndicators(
                period.from(),
                period.to(),
                activeFrom,
                new UsageIndicators.SuccessMetrics(
                        pct(unitWithin30Days(cohort, cohortIds, start, end), cohort.size()),
                        pct(fromVisitor, stage1Visitors),
                        students,
                        pct(returnedIn7Days(cohort, cohortIds, start, period), cohort.size()),
                        pct(answered, answered + skipped),
                        pct(confident, responses)),
                new UsageIndicators.Registrations(students, fromVisitor),
                new UsageIndicators.Visitors(sessions, stage1Visitors),
                new UsageIndicators.Progress(
                        active,
                        stageCompletions,
                        unitCompletions,
                        ratio(days.days(), days.students())),
                new UsageIndicators.Speech(answered, skipped),
                new UsageIndicators.Survey(
                        responses, average(confidence), average(overall), confidence, overall));
    }

    /** O CSV do período: UTF-8 com BOM, {@code ;}, vírgula decimal, sem identificador. */
    public byte[] csv(UsageIndicators indicators) {
        List<String[]> rows = new ArrayList<>();
        rows.add(
                new String[] {
                    "Período", DAY.format(indicators.from()) + " a " + DAY.format(indicators.to())
                });
        UsageIndicators.SuccessMetrics sm = indicators.successMetrics();
        rows.add(row(UsageLabels.SM1, sm.sm1UnitWithin30DaysPct()));
        rows.add(row(UsageLabels.SM2, sm.sm2VisitorConversionPct()));
        rows.add(row(UsageLabels.SM3, sm.sm3Registrations()));
        rows.add(row(UsageLabels.SM4, sm.sm4ReturnPct()));
        rows.add(row(UsageLabels.SM5, sm.sm5SpeechAnsweredPct()));
        rows.add(row(UsageLabels.SM6, sm.sm6ConfidencePct()));
        rows.add(row(UsageLabels.STUDENTS, indicators.registrations().students()));
        rows.add(row(UsageLabels.FROM_VISITOR, indicators.registrations().fromVisitor()));
        rows.add(row(UsageLabels.VISITOR_SESSIONS, indicators.visitors().sessions()));
        rows.add(row(UsageLabels.VISITOR_STAGE_1, indicators.visitors().stage1Completions()));
        rows.add(row(UsageLabels.ACTIVE_STUDENTS, indicators.progress().activeStudents()));
        rows.add(row(UsageLabels.STAGES, indicators.progress().stageCompletions()));
        rows.add(row(UsageLabels.UNITS, indicators.progress().unitCompletions()));
        rows.add(row(UsageLabels.ACTIVITY_DAYS, indicators.progress().averageActivityDays()));
        rows.add(row(UsageLabels.SPEECH_ANSWERED, indicators.speech().answered()));
        rows.add(row(UsageLabels.SPEECH_SKIPPED, indicators.speech().skipped()));
        rows.add(row(UsageLabels.SURVEY_RESPONSES, indicators.survey().responses()));
        rows.add(row(UsageLabels.CONFIDENCE_AVERAGE, indicators.survey().averageConfidence()));
        rows.add(row(UsageLabels.OVERALL_AVERAGE, indicators.survey().averageOverall()));
        for (UsageIndicators.ScoreCount score : indicators.survey().confidence()) {
            rows.add(row(UsageLabels.confidenceScore(score.score()), score.count()));
        }
        for (UsageIndicators.ScoreCount score : indicators.survey().overall()) {
            rows.add(row(UsageLabels.overallScore(score.score()), score.count()));
        }

        StringBuilder csv = new StringBuilder("﻿");
        for (String[] row : rows) {
            csv.append(row[0]).append(';').append(row[1]).append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** O nome do arquivo: {@code indicadores-de-uso-{from}-a-{to}.csv}. */
    public static String filename(UsagePeriod period) {
        return "indicadores-de-uso-" + period.from() + "-a-" + period.to() + ".csv";
    }

    /** SM-1: os cadastrados com {@code UNIT_COMPLETED} em até 30 dias do cadastro. */
    private long unitWithin30Days(
            List<Occurrence> cohort, Set<String> ids, Instant start, Instant end) {
        if (cohort.isEmpty()) {
            return 0;
        }
        Map<String, List<Instant>> units =
                this.events.occurrences(EventType.UNIT_COMPLETED, ids, start, end.plus(SM1_WINDOW));
        Set<String> converted = new HashSet<>();
        for (Occurrence registration : cohort) {
            Instant limit = registration.at().plus(SM1_WINDOW);
            for (Instant at : units.getOrDefault(registration.metricsId(), List.of())) {
                if (!at.isBefore(registration.at()) && !at.isAfter(limit)) {
                    converted.add(registration.metricsId());
                    break;
                }
            }
        }
        return converted.size();
    }

    /**
     * SM-4: os cadastrados com {@code ACTIVITY_COMPLETED} em ao menos 2 dias distintos (São Paulo)
     * dos 7 primeiros, contando o dia do cadastro.
     */
    private long returnedIn7Days(
            List<Occurrence> cohort, Set<String> ids, Instant start, UsagePeriod period) {
        if (cohort.isEmpty()) {
            return 0;
        }
        Map<String, List<Instant>> activities =
                this.events.occurrences(
                        EventType.ACTIVITY_COMPLETED,
                        ids,
                        start,
                        UsagePeriod.startOf(period.to().plusDays(SM4_DAYS)));
        Set<String> returned = new HashSet<>();
        for (Occurrence registration : cohort) {
            LocalDate first = LocalDate.ofInstant(registration.at(), UsagePeriod.ZONE);
            LocalDate last = first.plusDays(SM4_DAYS - 1L);
            Set<LocalDate> days = new HashSet<>();
            for (Instant at : activities.getOrDefault(registration.metricsId(), List.of())) {
                LocalDate day = LocalDate.ofInstant(at, UsagePeriod.ZONE);
                if (!at.isBefore(registration.at()) && !day.isAfter(last)) {
                    days.add(day);
                }
            }
            if (days.size() >= 2) {
                returned.add(registration.metricsId());
            }
        }
        return returned.size();
    }

    private static List<UsageIndicators.ScoreCount> scores(Map<Integer, Long> histogram) {
        List<UsageIndicators.ScoreCount> scores = new ArrayList<>();
        for (int score = 1; score <= 5; score++) {
            scores.add(new UsageIndicators.ScoreCount(score, histogram.getOrDefault(score, 0L)));
        }
        return scores;
    }

    private static long total(List<UsageIndicators.ScoreCount> scores) {
        return scores.stream().mapToLong(UsageIndicators.ScoreCount::count).sum();
    }

    private static Double average(List<UsageIndicators.ScoreCount> scores) {
        long sum = 0;
        for (UsageIndicators.ScoreCount score : scores) {
            sum += score.score() * score.count();
        }
        return ratio(sum, total(scores));
    }

    /** {@code 100 × part ÷ whole} com uma casa; nulo com {@code whole} zero. */
    static Double pct(long part, long whole) {
        return (whole == 0) ? null : round(BigDecimal.valueOf(part * 100L), whole);
    }

    /** {@code part ÷ whole} com uma casa; nulo com {@code whole} zero. */
    static Double ratio(long part, long whole) {
        return (whole == 0) ? null : round(BigDecimal.valueOf(part), whole);
    }

    private static Double round(BigDecimal part, long whole) {
        return part.divide(BigDecimal.valueOf(whole), 1, RoundingMode.HALF_UP).doubleValue();
    }

    private static String[] row(String label, long value) {
        return new String[] {label, Long.toString(value)};
    }

    private static String[] row(String label, Double value) {
        return new String[] {
            label,
            (value == null)
                    ? ""
                    : BigDecimal.valueOf(value)
                            .setScale(1, RoundingMode.HALF_UP)
                            .toPlainString()
                            .replace('.', ',')
        };
    }
}
