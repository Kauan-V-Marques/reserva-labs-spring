package br.dev.kauan.reservalabs.reservation;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Calcula os horários livres de um dia: expediente menos as reservas confirmadas.
 *
 * <p>Reservas que caem total ou parcialmente fora do expediente (por exemplo, depois que o horário do
 * laboratório foi alterado) são recortadas ao expediente, então nenhum horário livre passa do fechamento.
 */
public final class AvailabilityCalculator {

    private AvailabilityCalculator() {
    }

    public static List<TimeRange> freeSlots(LocalTime opensAt, LocalTime closesAt, List<TimeRange> busy) {
        List<TimeRange> sorted = busy.stream().sorted(Comparator.comparing(TimeRange::start)).toList();
        List<TimeRange> free = new ArrayList<>();
        LocalTime cursor = opensAt;

        for (TimeRange reservation : sorted) {
            LocalTime start = min(max(reservation.start(), opensAt), closesAt);
            LocalTime end = min(reservation.end(), closesAt);
            if (start.isAfter(cursor)) {
                free.add(new TimeRange(cursor, start));
            }
            cursor = max(cursor, end);
        }
        if (closesAt.isAfter(cursor)) {
            free.add(new TimeRange(cursor, closesAt));
        }
        return free;
    }

    /**
     * Recorta os horários livres para começarem no mínimo em {@code earliest}, descartando os que já acabaram.
     * Usado para não oferecer horários que já passaram quando a consulta é para hoje.
     */
    public static List<TimeRange> notBefore(List<TimeRange> slots, LocalTime earliest) {
        return slots.stream()
                .filter(slot -> slot.end().isAfter(earliest))
                .map(slot -> slot.start().isBefore(earliest) ? new TimeRange(earliest, slot.end()) : slot)
                .toList();
    }

    private static LocalTime max(LocalTime a, LocalTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalTime min(LocalTime a, LocalTime b) {
        return a.isBefore(b) ? a : b;
    }
}
