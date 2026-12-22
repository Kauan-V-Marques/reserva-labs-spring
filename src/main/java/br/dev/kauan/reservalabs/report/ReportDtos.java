package br.dev.kauan.reservalabs.report;

import br.dev.kauan.reservalabs.reservation.ReservationDtos.LabSummary;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

public final class ReportDtos {

    private ReportDtos() {
    }

    /**
     * Uso de um laboratório no período: minutos de expediente, minutos reservados (só reservas confirmadas),
     * taxa de ocupação e taxa de cancelamento.
     */
    public record LabOccupancy(
            LabSummary laboratory, long openMinutes, long bookedMinutes, BigDecimal occupancyPercent,
            long confirmedReservations, long cancelledReservations, BigDecimal cancellationRatePercent,
            BigDecimal averageAttendees) {
    }

    /** Minutos reservados em cada hora do dia, somando todos os laboratórios (base para um mapa de calor). */
    public record HourUsage(int hour, long bookedMinutes) {
    }

    public record WeekdayUsage(DayOfWeek dayOfWeek, long bookedMinutes) {
    }

    public record OccupancyReport(
            LocalDate from, LocalDate to, int days, long openMinutes, long bookedMinutes, BigDecimal occupancyPercent,
            List<LabOccupancy> laboratories, List<HourUsage> byHour, List<WeekdayUsage> byWeekday) {
    }
}
