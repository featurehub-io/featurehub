package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import io.featurehub.mr.model.ScheduledRolloutResult;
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
 * What a run did to one target, or a step back to one part of a feature value.
 */
@Entity
@Table(name = "fh_sched_rollout_log")
@Index(unique = true, name = "idx_sched_ro_log_unique", columnNames = {"fk_tick_id", "target_id"})
@Index(name = "idx_sched_ro_log_back", columnNames = {"fk_step_back_id"})
@Index(name = "idx_sched_ro_log_fv", columnNames = {"fv_id"})
public class DbScheduledRolloutLog extends Model {
  @Id
  private UUID id;

  @ManyToOne
  @JoinColumn(name = "fk_tick_id")
  @Column(name = "fk_tick_id")
  private DbScheduledRolloutTick tick;

  @ManyToOne
  @JoinColumn(name = "fk_step_back_id")
  @Column(name = "fk_step_back_id")
  private DbScheduledRolloutStepBack stepBack;

  @Column(name = "fv_id")
  private UUID featureValueId;

  /** null for a step back. Not linked, as an edit can remove a target that was only ever skipped */
  @Column(name = "target_id")
  private UUID targetId;

  @Enumerated(EnumType.STRING)
  @Column(name = "result", nullable = false, length = 40)
  private ScheduledRolloutResult result;

  @Column(name = "message", length = 500)
  private String message;

  /** the version of the feature value it made */
  @Column(name = "fv_version")
  private Long fvVersion;

  @Column(name = "when_logged", nullable = false)
  private Instant whenLogged;

  public UUID getId() {
    return id;
  }

  public @Nullable DbScheduledRolloutTick getTick() {
    return tick;
  }

  public void setTick(@Nullable DbScheduledRolloutTick tick) {
    this.tick = tick;
  }

  public @Nullable DbScheduledRolloutStepBack getStepBack() {
    return stepBack;
  }

  public void setStepBack(@Nullable DbScheduledRolloutStepBack stepBack) {
    this.stepBack = stepBack;
  }

  public @Nullable UUID getFeatureValueId() {
    return featureValueId;
  }

  public void setFeatureValueId(@Nullable UUID featureValueId) {
    this.featureValueId = featureValueId;
  }

  public @Nullable UUID getTargetId() {
    return targetId;
  }

  public void setTargetId(@Nullable UUID targetId) {
    this.targetId = targetId;
  }

  public @NotNull ScheduledRolloutResult getResult() {
    return result;
  }

  public void setResult(@NotNull ScheduledRolloutResult result) {
    this.result = result;
  }

  public @Nullable String getMessage() {
    return message;
  }

  public void setMessage(@Nullable String message) {
    this.message = message;
  }

  public @Nullable Long getFvVersion() {
    return fvVersion;
  }

  public void setFvVersion(@Nullable Long fvVersion) {
    this.fvVersion = fvVersion;
  }

  public @NotNull Instant getWhenLogged() {
    return whenLogged;
  }

  public void setWhenLogged(@NotNull Instant whenLogged) {
    this.whenLogged = whenLogged;
  }
}
