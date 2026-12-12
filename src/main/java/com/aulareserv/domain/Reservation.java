package com.aulareserv.domain;

import com.aulareserv.domain.enumeration.ReservationStatus;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

/**
 * A reservation made by a JHipster {@link User} for a {@link Space} in a semi-open interval [startTime, endTime).
 */
@Entity
@Table(name = "reservation")
public class Reservation extends AbstractAuditingEntity<Long> implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "space_id", nullable = false)
    private Space space;

    @NotNull
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @NotNull
    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @NotNull
    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 30, nullable = false)
    private ReservationStatus status;

    @NotBlank
    @Size(min = 5, max = 250)
    @Column(name = "purpose", length = 250, nullable = false)
    private String purpose;

    @Size(max = 250)
    @Column(name = "review_reason", length = 250)
    private String reviewReason;

    @Size(max = 50)
    @Column(name = "reviewed_by", length = 50)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Size(max = 250)
    @Column(name = "cancellation_reason", length = 250)
    private String cancellationReason;

    @Size(max = 50)
    @Column(name = "cancelled_by", length = 50)
    private String cancelledBy;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Override
    public Long getId() {
        return this.id;
    }

    public Reservation id(Long id) {
        this.setId(id);
        return this;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Space getSpace() {
        return this.space;
    }

    public Reservation space(Space space) {
        this.setSpace(space);
        return this;
    }

    public void setSpace(Space space) {
        this.space = space;
    }

    public User getUser() {
        return this.user;
    }

    public Reservation user(User user) {
        this.setUser(user);
        return this;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public Instant getStartTime() {
        return this.startTime;
    }

    public Reservation startTime(Instant startTime) {
        this.setStartTime(startTime);
        return this;
    }

    public void setStartTime(Instant startTime) {
        this.startTime = startTime;
    }

    public Instant getEndTime() {
        return this.endTime;
    }

    public Reservation endTime(Instant endTime) {
        this.setEndTime(endTime);
        return this;
    }

    public void setEndTime(Instant endTime) {
        this.endTime = endTime;
    }

    public ReservationStatus getStatus() {
        return this.status;
    }

    public Reservation status(ReservationStatus status) {
        this.setStatus(status);
        return this;
    }

    public void setStatus(ReservationStatus status) {
        this.status = status;
    }

    public String getPurpose() {
        return this.purpose;
    }

    public Reservation purpose(String purpose) {
        this.setPurpose(purpose);
        return this;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public String getReviewReason() {
        return this.reviewReason;
    }

    public Reservation reviewReason(String reviewReason) {
        this.setReviewReason(reviewReason);
        return this;
    }

    public void setReviewReason(String reviewReason) {
        this.reviewReason = reviewReason;
    }

    public String getReviewedBy() {
        return this.reviewedBy;
    }

    public Reservation reviewedBy(String reviewedBy) {
        this.setReviewedBy(reviewedBy);
        return this;
    }

    public void setReviewedBy(String reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public Instant getReviewedAt() {
        return this.reviewedAt;
    }

    public Reservation reviewedAt(Instant reviewedAt) {
        this.setReviewedAt(reviewedAt);
        return this;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getCancellationReason() {
        return this.cancellationReason;
    }

    public Reservation cancellationReason(String cancellationReason) {
        this.setCancellationReason(cancellationReason);
        return this;
    }

    public void setCancellationReason(String cancellationReason) {
        this.cancellationReason = cancellationReason;
    }

    public String getCancelledBy() {
        return this.cancelledBy;
    }

    public Reservation cancelledBy(String cancelledBy) {
        this.setCancelledBy(cancelledBy);
        return this;
    }

    public void setCancelledBy(String cancelledBy) {
        this.cancelledBy = cancelledBy;
    }

    public Instant getCancelledAt() {
        return this.cancelledAt;
    }

    public Reservation cancelledAt(Instant cancelledAt) {
        this.setCancelledAt(cancelledAt);
        return this;
    }

    public void setCancelledAt(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Reservation)) {
            return false;
        }
        return getId() != null && getId().equals(((Reservation) o).getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return (
            "Reservation{" +
            "id=" +
            getId() +
            ", startTime=" +
            getStartTime() +
            ", endTime=" +
            getEndTime() +
            ", status='" +
            getStatus() +
            "'" +
            "}"
        );
    }
}
