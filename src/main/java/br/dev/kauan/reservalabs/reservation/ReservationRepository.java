package br.dev.kauan.reservalabs.reservation;

import br.dev.kauan.reservalabs.reservation.Reservation.Status;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface ReservationRepository extends JpaRepository<Reservation, Long>, JpaSpecificationExecutor<Reservation> {

    /** Duas faixas se sobrepõem quando uma começa antes de a outra terminar, e vice-versa. */
    @Query("""
            select count(r) > 0 from Reservation r
             where r.laboratory.id = :laboratoryId
               and r.status = :status
               and r.startsAt < :endsAt
               and r.endsAt > :startsAt
            """)
    boolean existsOverlapWithStatus(Long laboratoryId, LocalDateTime startsAt, LocalDateTime endsAt, Status status);

    @Query("""
            select r from Reservation r
             where r.laboratory.id = :laboratoryId
               and r.status = :status
               and r.startsAt >= :from and r.startsAt < :to
             order by r.startsAt
            """)
    List<Reservation> findByStatusBetween(Long laboratoryId, LocalDateTime from, LocalDateTime to, Status status);

    /** Igual à checagem de sobreposição, ignorando a própria reserva (usado ao remarcar). */
    @Query("""
            select count(r) > 0 from Reservation r
             where r.laboratory.id = :laboratoryId
               and r.status = :status
               and r.id <> :excludedId
               and r.startsAt < :endsAt
               and r.endsAt > :startsAt
            """)
    boolean existsOverlapWithStatusExcluding(Long laboratoryId, LocalDateTime startsAt, LocalDateTime endsAt,
                                             Status status, Long excludedId);

    /** Todas as reservas (qualquer status) que começam no período, já com o laboratório, para os relatórios. */
    @Query("""
            select r from Reservation r
              join fetch r.laboratory
             where r.startsAt >= :from and r.startsAt < :to
             order by r.startsAt
            """)
    List<Reservation> findAllStartingBetween(LocalDateTime from, LocalDateTime to);

    /** Se já existe uma reserva (qualquer status) da pessoa no laboratório e horário; usado pelos dados de demo. */
    @Query("""
            select count(r) > 0 from Reservation r
             where r.laboratory.id = :laboratoryId
               and r.startsAt = :startsAt
               and r.requesterEmail = :requesterEmail
            """)
    boolean existsByLaboratoryIdAndStartsAtAndRequesterEmail(Long laboratoryId, LocalDateTime startsAt,
                                                            String requesterEmail);

    @EntityGraph(attributePaths = "laboratory")
    List<Reservation> findBySeriesIdOrderByStartsAt(UUID seriesId);

    /** Busca paginada carregando o laboratório junto (evita uma consulta por reserva). */
    @Override
    @EntityGraph(attributePaths = "laboratory")
    Page<Reservation> findAll(Specification<Reservation> spec, Pageable pageable);

    default boolean existsConfirmedOverlapExcluding(Long laboratoryId, LocalDateTime startsAt, LocalDateTime endsAt,
                                                    Long excludedId) {
        return existsOverlapWithStatusExcluding(laboratoryId, startsAt, endsAt, Status.CONFIRMED, excludedId);
    }

    default boolean existsConfirmedOverlap(Long laboratoryId, LocalDateTime startsAt, LocalDateTime endsAt) {
        return existsOverlapWithStatus(laboratoryId, startsAt, endsAt, Status.CONFIRMED);
    }

    default List<Reservation> findConfirmedBetween(Long laboratoryId, LocalDateTime from, LocalDateTime to) {
        return findByStatusBetween(laboratoryId, from, to, Status.CONFIRMED);
    }

    // Filtros opcionais da listagem; cada um vira "sem restrição" quando o valor não é informado

    static Specification<Reservation> laboratory(Long laboratoryId) {
        return laboratoryId == null
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.equal(root.get("laboratory").get("id"), laboratoryId);
    }

    static Specification<Reservation> requester(String email) {
        return email == null || email.isBlank()
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.equal(root.get("requesterEmail"), email.trim().toLowerCase());
    }

    static Specification<Reservation> startsFrom(LocalDateTime from) {
        return from == null
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("startsAt"), from);
    }

    static Specification<Reservation> startsBefore(LocalDateTime to) {
        return to == null
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.lessThan(root.get("startsAt"), to);
    }

    static Specification<Reservation> status(Status status) {
        return status == null
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.equal(root.get("status"), status);
    }
}
