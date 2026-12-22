package br.dev.kauan.reservalabs.lab;

import br.dev.kauan.reservalabs.reservation.Reservation;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface LaboratoryRepository extends JpaRepository<Laboratory, Long>, JpaSpecificationExecutor<Laboratory> {

    List<Laboratory> findByActiveTrueOrderByCode();

    boolean existsByCodeIgnoreCase(String code);

    /** Trava o laboratório até o fim da transação para serializar reservas concorrentes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Laboratory l where l.id = :id")
    Optional<Laboratory> findByIdForUpdate(Long id);

    /**
     * Laboratórios ativos, abertos no horário, com capacidade para a turma e sem reserva sobreposta.
     * Ordena pela menor capacidade suficiente, para não ocupar um laboratório grande com uma turma pequena.
     */
    @Query("""
            select l from Laboratory l
             where l.active = true
               and l.capacity >= :attendees
               and l.opensAt <= :startTime
               and l.closesAt >= :endTime
               and not exists (
                   select r.id from Reservation r
                    where r.laboratory = l
                      and r.status = :status
                      and r.startsAt < :endsAt
                      and r.endsAt > :startsAt)
             order by l.capacity, l.code
            """)
    List<Laboratory> findAvailable(int attendees, LocalTime startTime, LocalTime endTime,
                                   LocalDateTime startsAt, LocalDateTime endsAt, Reservation.Status status);

    // Filtros opcionais da listagem

    static Specification<Laboratory> activeOnly(boolean includeInactive) {
        return includeInactive
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.isTrue(root.get("active"));
    }

    static Specification<Laboratory> building(String building) {
        return building == null || building.isBlank()
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.equal(cb.lower(root.get("building")), building.trim().toLowerCase());
    }

    static Specification<Laboratory> minCapacity(Integer minCapacity) {
        return minCapacity == null
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("capacity"), minCapacity);
    }
}
