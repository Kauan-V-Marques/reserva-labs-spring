package br.dev.kauan.reservalabs.reservation;

import br.dev.kauan.reservalabs.common.Exceptions.BadRequestException;
import br.dev.kauan.reservalabs.common.Exceptions.BusinessRuleException;
import br.dev.kauan.reservalabs.common.Exceptions.ConflictException;
import br.dev.kauan.reservalabs.common.Exceptions.ForbiddenException;
import br.dev.kauan.reservalabs.common.Exceptions.NotFoundException;
import br.dev.kauan.reservalabs.lab.Laboratory;
import br.dev.kauan.reservalabs.lab.LaboratoryRepository;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.AvailabilityResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.LabSummary;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.PageResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.RescheduleRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.Slot;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    static final int MAX_PAGE_SIZE = 100;

    /** Campos aceitos em {@code sort} e a propriedade JPA de cada um. */
    private static final Map<String, String> SORTABLE = Map.of(
            "startsAt", "startsAt",
            "createdAt", "createdAt",
            "laboratory", "laboratory.code",
            "requesterName", "requesterName");

    private final ReservationRepository reservations;
    private final LaboratoryRepository laboratories;
    private final Clock clock;
    private final BookingMetrics metrics;

    public ReservationService(ReservationRepository reservations, LaboratoryRepository laboratories, Clock clock,
                              BookingMetrics metrics) {
        this.reservations = reservations;
        this.laboratories = laboratories;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Transactional
    public ReservationResponse create(ReservationRequest request) {
        // A trava no laboratório faz pedidos simultâneos para o mesmo lab esperarem a vez
        Laboratory lab = lockLaboratory(request.laboratoryId());

        LocalDateTime now = LocalDateTime.now(clock);
        ReservationRules.validate(lab, request.startsAt(), request.endsAt(), request.attendees(), now);

        if (reservations.existsConfirmedOverlap(lab.getId(), request.startsAt(), request.endsAt())) {
            metrics.conflict("create");
            throw new ConflictException("Laboratory %s is already booked in this period.".formatted(lab.getCode()));
        }

        Reservation reservation = new Reservation(lab, request.requesterName().trim(), request.requesterEmail().trim(),
                request.purpose().trim(), request.attendees(), request.startsAt(), request.endsAt(), now);
        Reservation saved = reservations.saveAndFlush(reservation);
        metrics.created("single", 1);
        log.info("Reservation {} created for laboratory {} on {}", saved.getId(), lab.getCode(), saved.getStartsAt());
        return ReservationResponse.from(saved);
    }

    /**
     * Cria a mesma reserva toda semana, tudo ou nada: se qualquer ocorrência quebrar uma regra (422) ou
     * colidir com outra reserva (409), nenhuma é gravada e a resposta lista as datas com problema.
     */
    @Transactional
    public SeriesResponse createSeries(SeriesRequest request) {
        Laboratory lab = lockLaboratory(request.laboratoryId());
        LocalDateTime now = LocalDateTime.now(clock);

        List<TimeWindow> occurrences = IntStream.range(0, request.weeks())
                .mapToObj(week -> new TimeWindow(request.startsAt().plusWeeks(week), request.endsAt().plusWeeks(week)))
                .toList();

        Map<String, String> broken = new LinkedHashMap<>();
        for (TimeWindow occurrence : occurrences) {
            try {
                ReservationRules.validate(lab, occurrence.startsAt(), occurrence.endsAt(), request.attendees(), now);
            } catch (BusinessRuleException ex) {
                broken.put(occurrence.startsAt().toLocalDate().toString(), ex.getMessage());
            }
        }
        if (!broken.isEmpty()) {
            throw new BusinessRuleException("Some occurrences of the series break the booking rules.",
                    Map.of("occurrences", broken));
        }

        List<String> conflicting = occurrences.stream()
                .filter(o -> reservations.existsConfirmedOverlap(lab.getId(), o.startsAt(), o.endsAt()))
                .map(o -> o.startsAt().toLocalDate().toString())
                .toList();
        if (!conflicting.isEmpty()) {
            metrics.conflict("series");
            throw new ConflictException("Laboratory %s is already booked on some dates of the series."
                    .formatted(lab.getCode()), Map.of("conflictingDates", conflicting));
        }

        UUID seriesId = UUID.randomUUID();
        List<Reservation> created = reservations.saveAllAndFlush(occurrences.stream()
                .map(o -> new Reservation(lab, request.requesterName().trim(), request.requesterEmail().trim(),
                        request.purpose().trim(), request.attendees(), o.startsAt(), o.endsAt(), now).inSeries(seriesId))
                .toList());
        metrics.created("series", created.size());
        log.info("Series {} created with {} reservations for laboratory {}", seriesId, created.size(), lab.getCode());
        return SeriesResponse.from(seriesId, created);
    }

    @Transactional(readOnly = true)
    public SeriesResponse getSeries(UUID seriesId) {
        return SeriesResponse.from(seriesId, findSeries(seriesId));
    }

    /** Cancela as ocorrências da série que ainda não começaram; as que já passaram ficam no histórico. */
    @Transactional
    public SeriesResponse cancelSeries(UUID seriesId, String requesterEmail) {
        List<Reservation> series = findSeries(seriesId);
        if (!series.getFirst().belongsTo(requesterEmail)) {
            throw new ForbiddenException("Only the person who made the reservations can cancel them.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<Reservation> changeable = series.stream().filter(r -> r.isChangeable(now)).toList();
        if (changeable.isEmpty()) {
            throw new BusinessRuleException("No occurrence of this series can be cancelled anymore.");
        }
        changeable.forEach(r -> r.cancel(now));
        reservations.flush();
        metrics.cancelled(changeable.size());
        return SeriesResponse.from(seriesId, series);
    }

    @Transactional(readOnly = true)
    public ReservationResponse get(Long id) {
        return ReservationResponse.from(find(id));
    }

    /**
     * Busca paginada. {@code date} filtra um dia; {@code from}/{@code to} (inclusivos) filtram um período.
     * {@code sort} aceita "campo" ou "campo,asc|desc".
     */
    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> search(ReservationSearch criteria, int page, int size, String sort) {
        LocalDate from = criteria.date() != null ? criteria.date() : criteria.from();
        LocalDate to = criteria.date() != null ? criteria.date() : criteria.to();
        if (from != null && to != null && from.isAfter(to)) {
            throw new BadRequestException("'from' must be on or before 'to'.");
        }

        Specification<Reservation> filter = Specification.allOf(
                ReservationRepository.laboratory(criteria.laboratoryId()),
                ReservationRepository.requester(criteria.email()),
                ReservationRepository.startsFrom(from == null ? null : from.atStartOfDay()),
                ReservationRepository.startsBefore(to == null ? null : to.plusDays(1).atStartOfDay()),
                ReservationRepository.status(criteria.status()));

        return PageResponse.from(reservations.findAll(filter, pageRequest(page, size, sort)), ReservationResponse::from);
    }

    @Transactional
    public ReservationResponse cancel(Long id, String requesterEmail) {
        Reservation reservation = find(id);
        if (!reservation.belongsTo(requesterEmail)) {
            throw new ForbiddenException("Only the person who made the reservation can cancel it.");
        }
        reservation.cancel(LocalDateTime.now(clock));
        reservations.flush();
        metrics.cancelled(1);
        return ReservationResponse.from(reservation);
    }

    /**
     * Remarca uma reserva para outro horário do mesmo laboratório, com as mesmas regras e a mesma trava
     * de uma reserva nova. O horário antigo fica livre na mesma transação.
     */
    @Transactional
    public ReservationResponse reschedule(Long id, RescheduleRequest request) {
        Reservation reservation = find(id);
        if (!reservation.belongsTo(request.requesterEmail())) {
            throw new ForbiddenException("Only the person who made the reservation can reschedule it.");
        }
        Laboratory lab = lockLaboratory(reservation.getLaboratory().getId());
        LocalDateTime now = LocalDateTime.now(clock);
        reservation.ensureCanReschedule(now);

        int attendees = request.attendees() == null ? reservation.getAttendees() : request.attendees();
        ReservationRules.validate(lab, request.startsAt(), request.endsAt(), attendees, now);
        if (reservations.existsConfirmedOverlapExcluding(lab.getId(), request.startsAt(), request.endsAt(), id)) {
            metrics.conflict("reschedule");
            throw new ConflictException("Laboratory %s is already booked in this period.".formatted(lab.getCode()));
        }

        reservation.reschedule(request.startsAt(), request.endsAt(), attendees, now);
        reservations.flush();
        metrics.rescheduled();
        return ReservationResponse.from(reservation);
    }

    @Transactional(readOnly = true)
    public AvailabilityResponse availability(Long laboratoryId, LocalDate date) {
        Laboratory lab = laboratories.findById(laboratoryId)
                .orElseThrow(() -> new NotFoundException("Laboratory %d not found.".formatted(laboratoryId)));

        List<TimeRange> busy = reservations
                .findConfirmedBetween(lab.getId(), date.atStartOfDay(), date.plusDays(1).atStartOfDay())
                .stream()
                .map(r -> new TimeRange(r.getStartsAt().toLocalTime(), r.getEndsAt().toLocalTime()))
                .toList();

        LocalDateTime now = LocalDateTime.now(clock);
        Optional<LocalTime> bookableFrom = lab.isActive() ? earliestBookableStart(date, now) : Optional.empty();

        List<Slot> free = bookableFrom
                .map(earliest -> AvailabilityCalculator.notBefore(
                        AvailabilityCalculator.freeSlots(lab.getOpensAt(), lab.getClosesAt(), busy), earliest))
                .orElse(List.of())
                .stream()
                .filter(slot -> slot.minutes() >= ReservationRules.MIN_DURATION.toMinutes())
                .map(Slot::from)
                .toList();

        return new AvailabilityResponse(new LabSummary(lab.getId(), lab.getCode(), lab.getName()), date,
                lab.getOpensAt(), lab.getClosesAt(), lab.isActive(), busy.stream().map(Slot::from).toList(), free);
    }

    /**
     * Laboratórios que aceitam a reserva do período informado: ativos, abertos no horário, com capacidade
     * suficiente e sem reserva confirmada sobreposta. Os menores que comportam a turma vêm primeiro.
     */
    @Transactional(readOnly = true)
    public List<Laboratory> availableLaboratories(LocalDateTime startsAt, LocalDateTime endsAt, int attendees) {
        ReservationRules.validatePeriod(startsAt, endsAt, LocalDateTime.now(clock));
        return laboratories.findAvailable(attendees, startsAt.toLocalTime(), endsAt.toLocalTime(), startsAt, endsAt,
                Reservation.Status.CONFIRMED);
    }

    /**
     * Primeiro horário em que ainda dá para começar uma reserva no dia: nenhum para dias passados ou além do
     * limite de antecedência; para hoje, o próximo slot depois de agora (a reserva precisa começar no futuro).
     */
    static Optional<LocalTime> earliestBookableStart(LocalDate date, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        if (date.isBefore(today) || date.isAfter(today.plusDays(ReservationRules.MAX_DAYS_AHEAD))) {
            return Optional.empty();
        }
        if (date.isAfter(today)) {
            return Optional.of(LocalTime.MIN);
        }
        LocalDateTime nextSlot = now.withSecond(0).withNano(0)
                .plusMinutes(ReservationRules.SLOT_MINUTES - now.getMinute() % ReservationRules.SLOT_MINUTES);
        return nextSlot.toLocalDate().equals(today) ? Optional.of(nextSlot.toLocalTime()) : Optional.empty();
    }

    /** Monta a página validando tamanho e campo de ordenação; o id desempata para a ordem ser estável. */
    static PageRequest pageRequest(int page, int size, String sort) {
        if (page < 0) {
            throw new BadRequestException("'page' must be 0 or greater.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("'size' must be between 1 and %d.".formatted(MAX_PAGE_SIZE));
        }

        String[] parts = sort.split(",");
        String property = SORTABLE.get(parts[0].trim());
        if (property == null || parts.length > 2) {
            throw new BadRequestException("Unsupported sort '%s'. Use one of %s, optionally followed by ',asc' or ',desc'."
                    .formatted(sort, SORTABLE.keySet().stream().sorted().toList()));
        }
        Sort.Direction direction = parts.length == 2
                ? Sort.Direction.fromOptionalString(parts[1].trim()).orElseThrow(
                        () -> new BadRequestException("Sort direction must be 'asc' or 'desc'."))
                : Sort.Direction.ASC;

        return PageRequest.of(page, size, Sort.by(direction, property).and(Sort.by(direction, "id")));
    }

    private Laboratory lockLaboratory(Long laboratoryId) {
        return laboratories.findByIdForUpdate(laboratoryId)
                .orElseThrow(() -> new NotFoundException("Laboratory %d not found.".formatted(laboratoryId)));
    }

    private List<Reservation> findSeries(UUID seriesId) {
        List<Reservation> series = reservations.findBySeriesIdOrderByStartsAt(seriesId);
        if (series.isEmpty()) {
            throw new NotFoundException("Reservation series %s not found.".formatted(seriesId));
        }
        return series;
    }

    private Reservation find(Long id) {
        return reservations.findById(id)
                .orElseThrow(() -> new NotFoundException("Reservation %d not found.".formatted(id)));
    }

    /** Período de uma ocorrência da série. */
    private record TimeWindow(LocalDateTime startsAt, LocalDateTime endsAt) {
    }

    /** Filtros opcionais da busca de reservas. */
    public record ReservationSearch(Long laboratoryId, LocalDate date, LocalDate from, LocalDate to, String email,
                                    Reservation.Status status) {
    }
}
