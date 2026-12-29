package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import io.featurehub.mr.model.ScheduledRolloutTickKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A run of a scheduled rollout at one point: the scheduler's queue. Every server polls it, and one claims each.
 * It has its organisation, so the servers can share their time fairly between organisations.
 */
@Entity
@Table(name = "fh_sched_rollout_tick")
@Index(unique = true, name = "idx_sched_ro_tick_unique", columnNames = {"fk_rollout_id", "generation", "point_at", "run_no"})
@Index(name = "idx_sched_ro_tick_due", columnNames = {"done_at", "fire_at"})
public class DbScheduledRolloutTick extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_rollout_id")
  @Column(name = "fk_rollout_id", nullable = false)
  private DbScheduledRollout rollout;

  @Column(name = "fk_organization_id", nullable = false)
  private UUID organizationId;

  /** the point it applies, or the last one if it applies several */
  @Column(name = "point_at", nullable = false)
  private Instant pointAt;

  @Column(name = "generation", nullable = false)
  private long generation;

  @Column(name = "fire_at", nullable = false)
  private Instant fireAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "tick_kind", nullable = false, length = 20)
  private ScheduledRolloutTickKind tickKind;

  /** 0 for a point, then the next number for each other run at it */
  @Column(name = "run_no", nullable = false)
  private int runNo;

  @Column(name = "claimed_by", length = 100)
  private String claimedBy;

  /** moves on as the run does, so one that has stopped can be taken over */
  @Column(name = "claimed_at")
  private Instant claimedAt;

  /** never changes, so a run that started on time isn't missed however often it is taken over */
  @Column(name = "first_claimed_at")
  private Instant firstClaimedAt;

  @Column(name = "done_at")
  private Instant doneAt;

  @Column(name = "outcome", length = 30)
  private String outcome;

  /** when it was stepped back */
  @Column(name = "undone_at")
  private Instant undoneAt;

  public UUID getId() {
    return id;
  }

  public @NotNull DbScheduledRollout getRollout() {
    return rollout;
  }

  public void setRollout(@NotNull DbScheduledRollout rollout) {
    this.rollout = rollout;
  }

  public @NotNull UUID getOrganizationId() {
    return organizationId;
  }

  public void setOrganizationId(@NotNull UUID organizationId) {
    this.organizationId = organizationId;
  }

  public @NotNull Instant getPointAt() {
    return pointAt;
  }

  public void setPointAt(@NotNull Instant pointAt) {
    this.pointAt = pointAt;
  }

  public long getGeneration() {
    return generation;
  }

  public void setGeneration(long generation) {
    this.generation = generation;
  }

  public @NotNull Instant getFireAt() {
    return fireAt;
  }

  public void setFireAt(@NotNull Instant fireAt) {
    this.fireAt = fireAt;
  }

  public @NotNull ScheduledRolloutTickKind getTickKind() {
    return tickKind;
  }

  public void setTickKind(@NotNull ScheduledRolloutTickKind tickKind) {
    this.tickKind = tickKind;
  }

  public int getRunNo() {
    return runNo;
  }

  public void setRunNo(int runNo) {
    this.runNo = runNo;
  }

  public @Nullable String getClaimedBy() {
    return claimedBy;
  }

  public void setClaimedBy(@Nullable String claimedBy) {
    this.claimedBy = claimedBy;
  }

  public @Nullable Instant getClaimedAt() {
    return claimedAt;
  }

  public void setClaimedAt(@Nullable Instant claimedAt) {
    this.claimedAt = claimedAt;
  }

  public @Nullable Instant getFirstClaimedAt() {
    return firstClaimedAt;
  }

  public void setFirstClaimedAt(@Nullable Instant firstClaimedAt) {
    this.firstClaimedAt = firstClaimedAt;
  }

  public @Nullable Instant getDoneAt() {
    return doneAt;
  }

  public void setDoneAt(@Nullable Instant doneAt) {
    this.doneAt = doneAt;
  }

  public @Nullable String getOutcome() {
    return outcome;
  }

  public void setOutcome(@Nullable String outcome) {
    this.outcome = outcome;
  }

  public @Nullable Instant getUndoneAt() {
    return undoneAt;
  }

  public void setUndoneAt(@Nullable Instant undoneAt) {
    this.undoneAt = undoneAt;
  }
}
