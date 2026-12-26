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
 * A feature value the scheduled rollout unlocks when it starts.
 */
@Entity
@Table(name = "fh_sched_rollout_unlock")
@Index(unique = true, name = "idx_sched_ro_unlock_unique", columnNames = {"fk_rollout_id", "fk_fv_id"})
@Index(name = "idx_sched_ro_unlock_fv", columnNames = {"fk_fv_id"})
public class DbScheduledRolloutUnlock extends Model {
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

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_who_decided")
  @Column(name = "fk_who_decided", nullable = false)
  private DbPerson whoDecided;

  @Column(name = "when_decided", nullable = false)
  private Instant whenDecided;

  @Column(name = "relock_at_end", nullable = false)
  private boolean relockAtEnd;

  /** null until it has been unlocked, and again once it is locked */
  @Column(name = "unlocked_at")
  private Instant unlockedAt;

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

  public @NotNull DbPerson getWhoDecided() {
    return whoDecided;
  }

  public void setWhoDecided(@NotNull DbPerson whoDecided) {
    this.whoDecided = whoDecided;
  }

  public @NotNull Instant getWhenDecided() {
    return whenDecided;
  }

  public void setWhenDecided(@NotNull Instant whenDecided) {
    this.whenDecided = whenDecided;
  }

  public boolean isRelockAtEnd() {
    return relockAtEnd;
  }

  public void setRelockAtEnd(boolean relockAtEnd) {
    this.relockAtEnd = relockAtEnd;
  }

  public @Nullable Instant getUnlockedAt() {
    return unlockedAt;
  }

  public void setUnlockedAt(@Nullable Instant unlockedAt) {
    this.unlockedAt = unlockedAt;
  }
}
