package br.dev.kauan.reservalabs.reservation;

import br.dev.kauan.reservalabs.reservation.ReservationDtos.CancelRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.PageResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.RescheduleRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesResponse;
import br.dev.kauan.reservalabs.reservation.ReservationService.ReservationSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reservations")
@Tag(name = "Reservations", description = "Bookings, rescheduling, cancellation and weekly series")
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @Operation(summary = "Book a lab", description = "422 when a booking rule is broken, 409 when the slot is taken.")
    @PostMapping
    public ResponseEntity<ReservationResponse> create(@Valid @RequestBody ReservationRequest request) {
        ReservationResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/api/reservations/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public ReservationResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @Operation(summary = "Search bookings",
            description = "Optional filters; page starts at 0, size up to 100, sort by startsAt, createdAt, laboratory "
                    + "or requesterName followed by ',asc' or ',desc'.")
    @GetMapping
    public PageResponse<ReservationResponse> search(
            @RequestParam(required = false) Long laboratoryId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) Reservation.Status status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "startsAt") String sort) {
        return service.search(new ReservationSearch(laboratoryId, date, from, to, email, status), page, size, sort);
    }

    @PostMapping("/{id}/cancel")
    public ReservationResponse cancel(@PathVariable Long id, @Valid @RequestBody CancelRequest request) {
        return service.cancel(id, request.requesterEmail());
    }

    @Operation(summary = "Reschedule a booking (only the requester, before it starts)")
    @PutMapping("/{id}/period")
    public ReservationResponse reschedule(@PathVariable Long id, @Valid @RequestBody RescheduleRequest request) {
        return service.reschedule(id, request);
    }

    @Operation(summary = "Book the same slot every week, all or nothing",
            description = "422 lists the dates that break a rule (occurrences), 409 lists the dates already taken "
                    + "(conflictingDates); nothing is saved in either case.")
    @PostMapping("/series")
    public ResponseEntity<SeriesResponse> createSeries(@Valid @RequestBody SeriesRequest request) {
        SeriesResponse created = service.createSeries(request);
        return ResponseEntity.created(URI.create("/api/reservations/series/" + created.seriesId())).body(created);
    }

    @GetMapping("/series/{seriesId}")
    public SeriesResponse getSeries(@PathVariable UUID seriesId) {
        return service.getSeries(seriesId);
    }

    @PostMapping("/series/{seriesId}/cancel")
    public SeriesResponse cancelSeries(@PathVariable UUID seriesId, @Valid @RequestBody CancelRequest request) {
        return service.cancelSeries(seriesId, request.requesterEmail());
    }
}
