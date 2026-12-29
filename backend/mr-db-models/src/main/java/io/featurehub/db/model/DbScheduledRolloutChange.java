package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Something a run changed on a feature value: what was there before, and what the run set. Stepping back uses these. It
 * is written in the transaction that makes the change.
 */
@Entity
@Table(name = "fh_sched_rollout_change")
@Index(name = "idx_sched_ro_change_fv", columnNames = {"fk_rollout_id", "fk_fv_id"})
public class DbScheduledRolloutChange extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_rollout_id")
  @Column(name = "fk_rollout_id", nullable = false)
  private DbScheduledRollout rollout;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_fv_id")
  @Column(name = "fk_fv_id", nullable = false)
  private DbFeatureValue featureValue;

  /** null for values locked again when it was cancelled */
  @ManyToOne
  @JoinColumn(name = "fk_tick_id")
  @Column(name = "fk_tick_id")
  private DbScheduledRolloutTick tick;

  /** the order the changes were made in */
  @Column(name = "change_no", nullable = false)
  private long changeNo;

  /** UNLOCK, STEP or RELOCK */
  @Column(name = "phase", nullable = false, length = 10)
  private String phase;

  /** null for a lock */
  @Column(name = "target_id")
  private UUID targetId;

  /** DEFAULT_VALUE, STRATEGY_FIELD, LINK_FIELD, GROUP_FEATURE_VALUE or LOCK */
  @Column(name = "change_kind", nullable = false, length = 30)
  private String changeKind;

  /** percentage or value, for a strategy or a link */
  @Column(name = "field", length = 20)
  private String field;

  /** JSON, as a step's changes are */
  @Lob
  @Column(name = "before_v")
  private String beforeV;

  @Lob
  @Column(name = "after_v")
  private String afterV;

  /** the version of the feature value it was made in */
  @Column(name = "fv_version")
  private Long fvVersion;

  @Column(name = "when_changed", nullable = false)
  private Instant whenChanged;

  @Column(name = "undone_at")
  private Instant undoneAt;

  @ManyToOne
  @JoinColumn(name = "fk_undone_by")
  @Column(name = "fk_undone_by")
  private DbPerson undoneBy;

  public UUID getId() {
    return id;
  }

  public @NotNull DbScheduledRollout getRollout() {
    return rollout;
  }

  public void setRollout(@NotNull DbScheduledRollout rollout) {
    this.rollout = rollout;
  }

  public @NotNull DbFeatureValue getFeatureValue() {
    return featureValue;
  }

  public void setFeatureValue(@NotNull DbFeatureValue featureValue) {
    this.featureValue = featureValue;
  }

  public @Nullable DbScheduledRolloutTick getTick() {
    return tick;
  }

  public void setTick(@Nullable DbScheduledRolloutTick tick) {
    this.tick = tick;
  }

  public long getChangeNo() {
    return changeNo;
  }

  public void setChangeNo(long changeNo) {
    this.changeNo = changeNo;
  }

  public @NotNull String getPhase() {
    return phase;
  }

  public void setPhase(@NotNull String phase) {
    this.phase = phase;
  }

  public @Nullable UUID getTargetId() {
    return targetId;
  }

  public void setTargetId(@Nullable UUID targetId) {
    this.targetId = targetId;
  }

  public @NotNull String getChangeKind() {
    return changeKind;
  }

  public void setChangeKind(@NotNull String changeKind) {
    this.changeKind = changeKind;
  }

  public @Nullable String getField() {
    return field;
  }

  public void setField(@Nullable String field) {
    this.field = field;
  }

  public @Nullable String getBeforeV() {
    return beforeV;
  }

  public void setBeforeV(@Nullable String beforeV) {
    this.beforeV = beforeV;
  }

  public @Nullable String getAfterV() {
    return afterV;
  }

  public void setAfterV(@Nullable String afterV) {
    this.afterV = afterV;
  }

  public @Nullable Long getFvVersion() {
    return fvVersion;
  }

  public void setFvVersion(@Nullable Long fvVersion) {
    this.fvVersion = fvVersion;
  }

  public @NotNull Instant getWhenChanged() {
    return whenChanged;
  }

  public void setWhenChanged(@NotNull Instant whenChanged) {
    this.whenChanged = whenChanged;
  }

  public @Nullable Instant getUndoneAt() {
    return undoneAt;
  }

  public void setUndoneAt(@Nullable Instant undoneAt) {
    this.undoneAt = undoneAt;
  }

  public @Nullable DbPerson getUndoneBy() {
    return undoneBy;
  }

  public void setUndoneBy(@Nullable DbPerson undoneBy) {
    this.undoneBy = undoneBy;
  }
}
