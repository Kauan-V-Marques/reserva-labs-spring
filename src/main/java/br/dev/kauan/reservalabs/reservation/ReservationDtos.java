package br.dev.kauan.reservalabs.reservation;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.domain.Page;

public final class ReservationDtos {

    private ReservationDtos() {
    }

    public record ReservationRequest(
            @NotNull Long laboratoryId,
            @NotBlank @Size(max = 100) String requesterName,
            @NotBlank @Email @Size(max = 120) String requesterEmail,
            @NotBlank @Size(max = 200) String purpose,
            @NotNull @Positive Integer attendees,
            @NotNull LocalDateTime startsAt,
            @NotNull LocalDateTime endsAt) {
    }

    public record CancelRequest(@NotBlank @Email String requesterEmail) {
    }

    /** Novo horário de uma reserva; {@code attendees} é opcional e mantém o valor atual quando omitido. */
    public record RescheduleRequest(
            @NotBlank @Email String requesterEmail,
            @NotNull LocalDateTime startsAt,
            @NotNull LocalDateTime endsAt,
            @Positive Integer attendees) {
    }

    /** Mesma reserva repetida toda semana, de {@code startsAt}/{@code endsAt} em diante, por {@code weeks} semanas. */
    public record SeriesRequest(
            @NotNull Long laboratoryId,
            @NotBlank @Size(max = 100) String requesterName,
            @NotBlank @Email @Size(max = 120) String requesterEmail,
            @NotBlank @Size(max = 200) String purpose,
            @NotNull @Positive Integer attendees,
            @NotNull LocalDateTime startsAt,
            @NotNull LocalDateTime endsAt,
            @NotNull @Min(2) @Max(ReservationRules.MAX_SERIES_WEEKS) Integer weeks) {
    }

    public record SeriesResponse(UUID seriesId, int occurrences, List<ReservationResponse> reservations) {

        static SeriesResponse from(UUID seriesId, List<Reservation> reservations) {
            return new SeriesResponse(seriesId, reservations.size(),
                    reservations.stream().map(ReservationResponse::from).toList());
        }
    }

    /** Página de resultados com os totais (índice da página começa em 0). */
    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

        public static <E, T> PageResponse<T> from(Page<E> page, Function<E, T> mapper) {
            return new PageResponse<>(page.getContent().stream().map(mapper).toList(), page.getNumber(),
                    page.getSize(), page.getTotalElements(), page.getTotalPages());
        }
    }

    public record LabSummary(Long id, String code, String name) {
    }

    public record ReservationResponse(
            Long id, LabSummary laboratory, String requesterName, String requesterEmail, String purpose,
            int attendees, LocalDateTime startsAt, LocalDateTime endsAt, Reservation.Status status,
            LocalDateTime createdAt, LocalDateTime cancelledAt, UUID seriesId, long version,
            LocalDateTime updatedAt) {

        public static ReservationResponse from(Reservation r) {
            var lab = r.getLaboratory();
            return new ReservationResponse(r.getId(), new LabSummary(lab.getId(), lab.getCode(), lab.getName()),
                    r.getRequesterName(), r.getRequesterEmail(), r.getPurpose(), r.getAttendees(),
                    r.getStartsAt(), r.getEndsAt(), r.getStatus(), r.getCreatedAt(), r.getCancelledAt(),
                    r.getSeriesId(), r.getVersion(), r.getUpdatedAt());
        }
    }

    public record Slot(LocalTime start, LocalTime end, long minutes) {

        static Slot from(TimeRange range) {
            return new Slot(range.start(), range.end(), range.minutes());
        }
    }

    public record AvailabilityResponse(
            LabSummary laboratory, LocalDate date, LocalTime opensAt, LocalTime closesAt,
            boolean acceptingReservations, List<Slot> reserved, List<Slot> free) {
    }
}
