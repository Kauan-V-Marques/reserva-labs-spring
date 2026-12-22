package br.dev.kauan.reservalabs.reservation;

import br.dev.kauan.reservalabs.reservation.ReservationDtos.CancelRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.PageResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.RescheduleRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesResponse;
import br.dev.kauan.reservalabs.reservation.ReservationService.ReservationSearch;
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
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ReservationResponse> create(@Valid @RequestBody ReservationRequest request) {
        ReservationResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/api/reservations/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public ReservationResponse get(@PathVariable Long id) {
        return service.get(id);
    }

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

    @PutMapping("/{id}/period")
    public ReservationResponse reschedule(@PathVariable Long id, @Valid @RequestBody RescheduleRequest request) {
        return service.reschedule(id, request);
    }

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
