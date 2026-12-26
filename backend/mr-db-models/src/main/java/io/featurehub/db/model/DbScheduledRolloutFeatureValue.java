package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A feature value a scheduled rollout covers.
 */
@Entity
@Table(name = "fh_sched_rollout_fv")
@Index(unique = true, name = "idx_sched_ro_fv_unique", columnNames = {"fk_rollout_id", "fk_fv_id"})
@Index(name = "idx_sched_ro_fv_live", columnNames = {"fk_fv_id", "live"})
public class DbScheduledRolloutFeatureValue extends Model {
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

  /** whether the scheduled rollout is live. A feature value is in only one live one */
  @Column(name = "live", nullable = false)
  private boolean live;

  /** the last point applied to this feature value. A later change that is due is outstanding */
  @Column(name = "position_at")
  private Instant positionAt;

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

  public boolean isLive() {
    return live;
  }

  public void setLive(boolean live) {
    this.live = live;
  }

  public @Nullable Instant getPositionAt() {
    return positionAt;
  }

  public void setPositionAt(@Nullable Instant positionAt) {
    this.positionAt = positionAt;
  }
}
