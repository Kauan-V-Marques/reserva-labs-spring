package br.dev.kauan.reservalabs.reservation;

import br.dev.kauan.reservalabs.common.Exceptions.BusinessRuleException;
import br.dev.kauan.reservalabs.lab.Laboratory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "reservations")
@EntityListeners(AuditingEntityListener.class)
public class Reservation {

    public enum Status { CONFIRMED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "laboratory_id")
    private Laboratory laboratory;

    @Column(nullable = false, length = 100)
    private String requesterName;

    @Column(nullable = false, length = 120)
    private String requesterEmail;

    @Column(nullable = false, length = 200)
    private String purpose;

    @Column(nullable = false)
    private int attendees;

    @Column(nullable = false)
    private LocalDateTime startsAt;

    @Column(nullable = false)
    private LocalDateTime endsAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.CONFIRMED;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime cancelledAt;

    /** Reservas criadas juntas como uma série semanal compartilham este identificador. */
    private UUID seriesId;

    /** Evita que um cancelamento e uma remarcação simultâneos se sobrescrevam. */
    @Version
    private long version;

    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    protected Reservation() {
        // exigido pelo JPA
    }

    public Reservation(Laboratory laboratory, String requesterName, String requesterEmail, String purpose,
                       int attendees, LocalDateTime startsAt, LocalDateTime endsAt, LocalDateTime createdAt) {
        this.laboratory = laboratory;
        this.requesterName = requesterName;
        this.requesterEmail = requesterEmail.toLowerCase();
        this.purpose = purpose;
        this.attendees = attendees;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.createdAt = createdAt;
    }

    public Reservation inSeries(UUID seriesId) {
        this.seriesId = seriesId;
        return this;
    }

    public void cancel(LocalDateTime now) {
        if (status == Status.CANCELLED) {
            throw new BusinessRuleException("Reservation is already cancelled.");
        }
        if (!startsAt.isAfter(now)) {
            throw new BusinessRuleException("Reservations that already started cannot be cancelled.");
        }
        status = Status.CANCELLED;
        cancelledAt = now;
    }

    /** Ainda pode ser cancelada ou remarcada: confirmada e sem ter começado. */
    public boolean isChangeable(LocalDateTime now) {
        return status == Status.CONFIRMED && startsAt.isAfter(now);
    }

    public void ensureCanReschedule(LocalDateTime now) {
        if (status == Status.CANCELLED) {
            throw new BusinessRuleException("Cancelled reservations cannot be rescheduled.");
        }
        if (!startsAt.isAfter(now)) {
            throw new BusinessRuleException("Reservations that already started cannot be rescheduled.");
        }
    }

    /** Muda o horário (e opcionalmente o número de pessoas); as regras do novo período são checadas antes. */
    public void reschedule(LocalDateTime newStartsAt, LocalDateTime newEndsAt, int newAttendees, LocalDateTime now) {
        ensureCanReschedule(now);
        this.startsAt = newStartsAt;
        this.endsAt = newEndsAt;
        this.attendees = newAttendees;
    }

    public boolean belongsTo(String email) {
        return requesterEmail.equalsIgnoreCase(email.trim());
    }

    public Long getId() {
        return id;
    }

    public Laboratory getLaboratory() {
        return laboratory;
    }

    public String getRequesterName() {
        return requesterName;
    }

    public String getRequesterEmail() {
        return requesterEmail;
    }

    public String getPurpose() {
        return purpose;
    }

    public int getAttendees() {
        return attendees;
    }

    public LocalDateTime getStartsAt() {
        return startsAt;
    }

    public LocalDateTime getEndsAt() {
        return endsAt;
    }

    public Status getStatus() {
        return status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getCancelledAt() {
        return cancelledAt;
    }

    public UUID getSeriesId() {
        return seriesId;
    }

    public long getVersion() {
        return version;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
