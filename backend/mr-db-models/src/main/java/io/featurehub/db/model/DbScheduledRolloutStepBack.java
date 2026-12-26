package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import io.featurehub.mr.model.ScheduledRolloutStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A time a scheduled rollout was stepped back.
 */
@Entity
@Table(name = "fh_sched_rollout_step_back")
@Index(name = "idx_sched_ro_step_back", columnNames = {"fk_rollout_id"})
public class DbScheduledRolloutStepBack extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_rollout_id")
  @Column(name = "fk_rollout_id", nullable = false)
  private DbScheduledRollout rollout;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_who")
  @Column(name = "fk_who", nullable = false)
  private DbPerson who;

  @Column(name = "when_started", nullable = false)
  private Instant whenStarted;

  @Column(name = "when_finished")
  private Instant whenFinished;

  @Column(name = "from_at")
  private Instant fromAt;

  /** null for before the first point */
  @Column(name = "to_at")
  private Instant toAt;

  @Column(name = "claimed_by", length = 100)
  private String claimedBy;

  /** moves on as it does, so one that has stopped can be told */
  @Column(name = "heartbeat_at")
  private Instant heartbeatAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "status_before", nullable = false, length = 30)
  private ScheduledRolloutStatus statusBefore;

  /** JSON: the target and field of each part put back whatever has changed since */
  @Lob
  @Column(name = "overwrite_conflicts")
  private String overwriteConflicts;

  /** COMPLETE or INCOMPLETE */
  @Column(name = "outcome", length = 20)
  private String outcome;

  public UUID getId() {
    return id;
  }

  public @NotNull DbScheduledRollout getRollout() {
    return rollout;
  }

  public void setRollout(@NotNull DbScheduledRollout rollout) {
    this.rollout = rollout;
  }

  public @NotNull DbPerson getWho() {
    return who;
  }

  public void setWho(@NotNull DbPerson who) {
    this.who = who;
  }

  public @NotNull Instant getWhenStarted() {
    return whenStarted;
  }

  public void setWhenStarted(@NotNull Instant whenStarted) {
    this.whenStarted = whenStarted;
  }

  public @Nullable Instant getWhenFinished() {
    return whenFinished;
  }

  public void setWhenFinished(@Nullable Instant whenFinished) {
    this.whenFinished = whenFinished;
  }

  public @Nullable Instant getFromAt() {
    return fromAt;
  }

  public void setFromAt(@Nullable Instant fromAt) {
    this.fromAt = fromAt;
  }

  public @Nullable Instant getToAt() {
    return toAt;
  }

  public void setToAt(@Nullable Instant toAt) {
    this.toAt = toAt;
  }

  public @Nullable String getClaimedBy() {
    return claimedBy;
  }

  public void setClaimedBy(@Nullable String claimedBy) {
    this.claimedBy = claimedBy;
  }

  public @Nullable Instant getHeartbeatAt() {
    return heartbeatAt;
  }

  public void setHeartbeatAt(@Nullable Instant heartbeatAt) {
    this.heartbeatAt = heartbeatAt;
  }

  public @NotNull ScheduledRolloutStatus getStatusBefore() {
    return statusBefore;
  }

  public void setStatusBefore(@NotNull ScheduledRolloutStatus statusBefore) {
    this.statusBefore = statusBefore;
  }

  public @Nullable String getOverwriteConflicts() {
    return overwriteConflicts;
  }

  public void setOverwriteConflicts(@Nullable String overwriteConflicts) {
    this.overwriteConflicts = overwriteConflicts;
  }

  public @Nullable String getOutcome() {
    return outcome;
  }

  public void setOutcome(@Nullable String outcome) {
    this.outcome = outcome;
  }
}
