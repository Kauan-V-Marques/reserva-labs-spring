package br.dev.kauan.reservalabs.lab;

import br.dev.kauan.reservalabs.common.ETags;
import br.dev.kauan.reservalabs.common.Exceptions.BadRequestException;
import br.dev.kauan.reservalabs.common.Exceptions.BusinessRuleException;
import br.dev.kauan.reservalabs.common.Exceptions.ConflictException;
import br.dev.kauan.reservalabs.common.Exceptions.NotFoundException;
import br.dev.kauan.reservalabs.lab.LaboratoryDtos.LaboratoryRequest;
import br.dev.kauan.reservalabs.lab.LaboratoryDtos.LaboratoryResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.AvailabilityResponse;
import br.dev.kauan.reservalabs.reservation.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/labs")
@Tag(name = "Labs", description = "Lab registry, daily availability and free-lab search")
public class LaboratoryController {

    private final LaboratoryRepository repository;
    private final ReservationService reservations;

    public LaboratoryController(LaboratoryRepository repository, ReservationService reservations) {
        this.repository = repository;
        this.reservations = reservations;
    }

    /** Laboratórios ativos (ou todos, com {@code includeInactive}), com filtros opcionais por prédio e capacidade. */
    @GetMapping
    @Transactional(readOnly = true)
    public List<LaboratoryResponse> list(
            @RequestParam(required = false) String building,
            @RequestParam(required = false) Integer minCapacity,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        Specification<Laboratory> filter = Specification.allOf(
                LaboratoryRepository.activeOnly(includeInactive),
                LaboratoryRepository.building(building),
                LaboratoryRepository.minCapacity(minCapacity));
        return repository.findAll(filter, Sort.by("code")).stream().map(LaboratoryResponse::from).toList();
    }

    /** Onde dá para reservar: laboratórios livres no período que comportam a turma, do menor para o maior. */
    @Operation(summary = "Labs that are free in a period and fit the group, smallest first")
    @GetMapping("/available")
    public List<LaboratoryResponse> available(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startsAt,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endsAt,
            @RequestParam(defaultValue = "1") int attendees) {
        if (attendees < 1) {
            throw new BadRequestException("'attendees' must be at least 1.");
        }
        return reservations.availableLaboratories(startsAt, endsAt, attendees).stream()
                .map(LaboratoryResponse::from)
                .toList();
    }

    /** Devolve o ETag com a versão; com If-None-Match igual à versão atual responde 304 sem corpo. */
    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<LaboratoryResponse> get(
            @PathVariable Long id, @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        Laboratory lab = find(id);
        if (ETags.matches(ifNoneMatch, lab.getVersion())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(ETags.of(lab.getVersion())).build();
        }
        return ResponseEntity.ok().eTag(ETags.of(lab.getVersion())).body(LaboratoryResponse.from(lab));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<LaboratoryResponse> create(@Valid @RequestBody LaboratoryRequest request) {
        checkHours(request);
        String code = request.code().toUpperCase();
        if (repository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("Laboratory code %s is already in use.".formatted(code));
        }
        Laboratory lab = repository.save(new Laboratory(code, request.name().trim(), request.building().trim(),
                request.capacity(), request.opensAt(), request.closesAt()));
        return ResponseEntity.created(URI.create("/api/labs/" + lab.getId()))
                .eTag(ETags.of(lab.getVersion()))
                .body(LaboratoryResponse.from(lab));
    }

    /** Com If-Match (ETag do GET), só grava se ninguém alterou o laboratório depois da leitura; senão 412. */
    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<LaboratoryResponse> update(
            @PathVariable Long id, @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody LaboratoryRequest request) {
        checkHours(request);
        Laboratory lab = find(id);
        ETags.checkIfMatch(ifMatch, lab.getVersion());
        lab.update(request.name().trim(), request.building().trim(), request.capacity(), request.opensAt(),
                request.closesAt(), request.active() == null || request.active());
        Laboratory saved = repository.saveAndFlush(lab);
        return ResponseEntity.ok().eTag(ETags.of(saved.getVersion())).body(LaboratoryResponse.from(saved));
    }

    @Operation(summary = "Booked and still bookable slots of a lab on a day")
    @GetMapping("/{id}/availability")
    public AvailabilityResponse availability(
            @PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reservations.availability(id, date);
    }

    private Laboratory find(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new NotFoundException("Laboratory %d not found.".formatted(id)));
    }

    private static void checkHours(LaboratoryRequest request) {
        if (!request.closesAt().isAfter(request.opensAt())) {
            throw new BusinessRuleException("Closing time must be after opening time.");
        }
    }
}
