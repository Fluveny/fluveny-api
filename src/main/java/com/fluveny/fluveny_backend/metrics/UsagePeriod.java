package com.fluveny.fluveny_backend.metrics;

import com.fluveny.fluveny_backend.platform.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * O período dos indicadores de uso (história 5.1): dias de {@code America/Sao_Paulo}, os dois
 * inclusivos, lidos como o intervalo {@code [from 00:00, to+1 00:00)} no fuso.
 *
 * @param from o primeiro dia
 * @param to o último dia
 */
public record UsagePeriod(LocalDate from, LocalDate to) {

    /** O fuso dos dias dos indicadores (AD-14). */
    public static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    /** O período mais longo aceito, em dias. */
    public static final int MAX_DAYS = 366;

    /**
     * O período validado contra o dia de hoje em São Paulo.
     *
     * @throws ApiException {@code 400 VALIDATION_FAILED} com {@code from} depois de {@code to},
     *     {@code to} depois de hoje ou mais de {@value #MAX_DAYS} dias
     */
    public static UsagePeriod of(LocalDate from, LocalDate to, Clock clock) {
        if (from.isAfter(to)) {
            throw invalid("from", "O início vem depois do fim.");
        }
        if (to.isAfter(LocalDate.now(clock.withZone(ZONE)))) {
            throw invalid("to", "O fim não pode ser depois de hoje.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw invalid("from", "O período passa de " + MAX_DAYS + " dias.");
        }
        return new UsagePeriod(from, to);
    }

    /** O começo do dia {@code day} em São Paulo. */
    public static Instant startOf(LocalDate day) {
        return day.atStartOfDay(ZONE).toInstant();
    }

    /** O começo do primeiro dia. */
    public Instant start() {
        return startOf(this.from);
    }

    /** O começo do dia seguinte ao último: o fim, exclusivo. */
    public Instant end() {
        return startOf(this.to.plusDays(1));
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_FAILED",
                "Período inválido. " + message,
                Map.of("errors", List.of(Map.of("field", field, "message", message))));
    }
}
