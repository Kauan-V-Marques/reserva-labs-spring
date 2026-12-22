package br.dev.kauan.reservalabs.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;

/** Cálculos de ocupação dos laboratórios, sem acesso a banco (fáceis de testar). */
public final class OccupancyCalculator {

    private OccupancyCalculator() {
    }

    /** Minutos de expediente de um laboratório em {@code days} dias (os laboratórios abrem todos os dias). */
    public static long openMinutes(LocalTime opensAt, LocalTime closesAt, long days) {
        return Duration.between(opensAt, closesAt).toMinutes() * days;
    }

    /**
     * Minutos reservados que caem dentro do expediente. Reservas antigas podem ficar fora do horário
     * depois que o expediente muda, e essa parte não conta como ocupação.
     */
    public static long bookedMinutes(LocalDateTime startsAt, LocalDateTime endsAt, LocalTime opensAt, LocalTime closesAt) {
        LocalTime start = max(startsAt.toLocalTime(), opensAt);
        LocalTime end = min(endsAt.toLocalTime(), closesAt);
        return end.isAfter(start) ? Duration.between(start, end).toMinutes() : 0;
    }

    /** Distribui os minutos da reserva pelas horas cheias do relógio (09:30–11:15 → 9h: 30, 10h: 60, 11h: 15). */
    public static void addMinutesByHour(LocalDateTime startsAt, LocalDateTime endsAt, Map<Integer, Long> minutesByHour) {
        LocalDateTime cursor = startsAt;
        while (cursor.isBefore(endsAt)) {
            LocalDateTime nextHour = cursor.withMinute(0).withSecond(0).withNano(0).plusHours(1);
            LocalDateTime sliceEnd = nextHour.isBefore(endsAt) ? nextHour : endsAt;
            minutesByHour.merge(cursor.getHour(), Duration.between(cursor, sliceEnd).toMinutes(), Long::sum);
            cursor = sliceEnd;
        }
    }

    /** {@code part} sobre {@code whole} em porcentagem com duas casas; zero quando não há base. */
    public static BigDecimal percent(long part, long whole) {
        if (whole <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        }
        return BigDecimal.valueOf(part * 100L).divide(BigDecimal.valueOf(whole), 2, RoundingMode.HALF_UP);
    }

    private static LocalTime max(LocalTime a, LocalTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalTime min(LocalTime a, LocalTime b) {
        return a.isBefore(b) ? a : b;
    }
}
