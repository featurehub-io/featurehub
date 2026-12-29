package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import io.featurehub.mr.model.ScheduledRolloutTargetState;
import io.featurehub.mr.model.ScheduledRolloutTargetType;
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
 * One thing a scheduled rollout sets on one feature value.
 */
@Entity
@Table(name = "fh_sched_rollout_target")
@Index(name = "idx_sched_ro_target_fv", columnNames = {"fk_rollout_id", "fk_fv_id"})
public class DbScheduledRolloutTarget extends Model {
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

  @Enumerated(EnumType.STRING)
  @Column(name = "target_type", nullable = false, length = 30)
  private ScheduledRolloutTargetType targetType;

  /** the inline strategy's id, the shared strategy's id or the feature group's id. Null for the default value */
  @Column(name = "strategy_ref", length = 100)
  private String strategyRef;

  /** its name when it was added, for showing after it is gone */
  @Column(name = "strategy_name", length = 255)
  private String strategyName;

  @Enumerated(EnumType.STRING)
  @Column(name = "state", nullable = false, length = 20)
  private ScheduledRolloutTargetState state;

  @Column(name = "warning", length = 500)
  private String warning;

  /** when it was taken out of the scheduled rollout, if some of its changes had been made: they stay */
  @Column(name = "when_removed")
  private Instant whenRemoved;

  /** the upstream's target it was copied from */
  @ManyToOne
  @JoinColumn(name = "fk_upstream_target")
  @Column(name = "fk_upstream_target")
  private DbScheduledRolloutTarget upstreamTarget;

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

  public @NotNull ScheduledRolloutTargetType getTargetType() {
    return targetType;
  }

  public void setTargetType(@NotNull ScheduledRolloutTargetType targetType) {
    this.targetType = targetType;
  }

  public @Nullable String getStrategyRef() {
    return strategyRef;
  }

  public void setStrategyRef(@Nullable String strategyRef) {
    this.strategyRef = strategyRef;
  }

  public @Nullable String getStrategyName() {
    return strategyName;
  }

  public void setStrategyName(@Nullable String strategyName) {
    this.strategyName = strategyName;
  }

  public @NotNull ScheduledRolloutTargetState getState() {
    return state;
  }

  public void setState(@NotNull ScheduledRolloutTargetState state) {
    this.state = state;
  }

  public @Nullable String getWarning() {
    return warning;
  }

  public void setWarning(@Nullable String warning) {
    this.warning = warning;
  }

  public @Nullable Instant getWhenRemoved() {
    return whenRemoved;
  }

  public void setWhenRemoved(@Nullable Instant whenRemoved) {
    this.whenRemoved = whenRemoved;
  }

  public @Nullable DbScheduledRolloutTarget getUpstreamTarget() {
    return upstreamTarget;
  }

  public void setUpstreamTarget(@Nullable DbScheduledRolloutTarget upstreamTarget) {
    this.upstreamTarget = upstreamTarget;
  }
}
