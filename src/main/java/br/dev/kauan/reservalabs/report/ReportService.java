package br.dev.kauan.reservalabs.report;

import br.dev.kauan.reservalabs.common.Exceptions.BadRequestException;
import br.dev.kauan.reservalabs.common.Exceptions.NotFoundException;
import br.dev.kauan.reservalabs.lab.Laboratory;
import br.dev.kauan.reservalabs.lab.LaboratoryRepository;
import br.dev.kauan.reservalabs.report.ReportDtos.HourUsage;
import br.dev.kauan.reservalabs.report.ReportDtos.LabOccupancy;
import br.dev.kauan.reservalabs.report.ReportDtos.OccupancyReport;
import br.dev.kauan.reservalabs.report.ReportDtos.WeekdayUsage;
import br.dev.kauan.reservalabs.reservation.Reservation;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.LabSummary;
import br.dev.kauan.reservalabs.reservation.ReservationRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportService {

    /** Um trimestre: o relatório carrega as reservas do período em memória. */
    static final int MAX_DAYS = 92;

    private final ReservationRepository reservations;
    private final LaboratoryRepository laboratories;

    public ReportService(ReservationRepository reservations, LaboratoryRepository laboratories) {
        this.reservations = reservations;
        this.laboratories = laboratories;
    }

    /**
     * Ocupação dos laboratórios entre {@code from} e {@code to} (inclusive): por laboratório, por hora do dia
     * e por dia da semana. Sem {@code laboratoryId}, entram os laboratórios ativos e os que tiveram reservas.
     */
    @Transactional(readOnly = true)
    public OccupancyReport occupancy(LocalDate from, LocalDate to, Long laboratoryId) {
        if (from.isAfter(to)) {
            throw new BadRequestException("'from' must be on or before 'to'.");
        }
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        if (days > MAX_DAYS) {
            throw new BadRequestException("The period can have at most %d days.".formatted(MAX_DAYS));
        }

        List<Reservation> inPeriod = reservations
                .findAllStartingBetween(from.atStartOfDay(), to.plusDays(1).atStartOfDay()).stream()
                .filter(r -> laboratoryId == null || r.getLaboratory().getId().equals(laboratoryId))
                .toList();
        Map<Long, List<Reservation>> byLab = inPeriod.stream()
                .collect(Collectors.groupingBy(r -> r.getLaboratory().getId()));

        Map<Integer, Long> byHour = new TreeMap<>();
        Map<DayOfWeek, Long> byWeekday = new EnumMap<>(DayOfWeek.class);
        List<LabOccupancy> labs = laboratoriesInReport(laboratoryId, inPeriod).stream()
                .map(lab -> labOccupancy(lab, byLab.getOrDefault(lab.getId(), List.of()), days, byHour, byWeekday))
                .toList();

        long open = labs.stream().mapToLong(LabOccupancy::openMinutes).sum();
        long booked = labs.stream().mapToLong(LabOccupancy::bookedMinutes).sum();
        return new OccupancyReport(from, to, (int) days, open, booked, OccupancyCalculator.percent(booked, open), labs,
                byHour.entrySet().stream().map(e -> new HourUsage(e.getKey(), e.getValue())).toList(),
                byWeekday.entrySet().stream().map(e -> new WeekdayUsage(e.getKey(), e.getValue())).toList());
    }

    private static LabOccupancy labOccupancy(Laboratory lab, List<Reservation> reservations, long days,
                                             Map<Integer, Long> byHour, Map<DayOfWeek, Long> byWeekday) {
        List<Reservation> confirmed = reservations.stream()
                .filter(r -> r.getStatus() == Reservation.Status.CONFIRMED)
                .toList();

        long booked = 0;
        for (Reservation r : confirmed) {
            long minutes = OccupancyCalculator.bookedMinutes(r.getStartsAt(), r.getEndsAt(), lab.getOpensAt(),
                    lab.getClosesAt());
            booked += minutes;
            byWeekday.merge(r.getStartsAt().getDayOfWeek(), minutes, Long::sum);
            OccupancyCalculator.addMinutesByHour(r.getStartsAt(), r.getEndsAt(), byHour);
        }

        BigDecimal averageAttendees = confirmed.isEmpty()
                ? BigDecimal.ZERO.setScale(1, RoundingMode.UNNECESSARY)
                : BigDecimal.valueOf(confirmed.stream().mapToLong(Reservation::getAttendees).sum())
                        .divide(BigDecimal.valueOf(confirmed.size()), 1, RoundingMode.HALF_UP);
        long cancelled = reservations.size() - confirmed.size();
        long open = OccupancyCalculator.openMinutes(lab.getOpensAt(), lab.getClosesAt(), days);

        return new LabOccupancy(new LabSummary(lab.getId(), lab.getCode(), lab.getName()), open, booked,
                OccupancyCalculator.percent(booked, open), confirmed.size(), cancelled,
                OccupancyCalculator.percent(cancelled, reservations.size()), averageAttendees);
    }

    private List<Laboratory> laboratoriesInReport(Long laboratoryId, List<Reservation> inPeriod) {
        if (laboratoryId != null) {
            return List.of(laboratories.findById(laboratoryId)
                    .orElseThrow(() -> new NotFoundException("Laboratory %d not found.".formatted(laboratoryId))));
        }
        Map<Long, Laboratory> labs = new LinkedHashMap<>();
        laboratories.findByActiveTrueOrderByCode().forEach(lab -> labs.put(lab.getId(), lab));
        inPeriod.forEach(r -> labs.putIfAbsent(r.getLaboratory().getId(), r.getLaboratory()));
        return labs.values().stream().sorted(Comparator.comparing(Laboratory::getCode)).toList();
    }
}
