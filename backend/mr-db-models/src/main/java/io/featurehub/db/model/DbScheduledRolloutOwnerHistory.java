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
 * Each change of a scheduled rollout's owner or enabler. Role and reason are plain text, so new ones need no migration.
 */
@Entity
@Table(name = "fh_sched_rollout_own_hist")
@Index(name = "idx_sched_ro_own_hist", columnNames = {"fk_rollout_id"})
public class DbScheduledRolloutOwnerHistory extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_rollout_id")
  @Column(name = "fk_rollout_id", nullable = false)
  private DbScheduledRollout rollout;

  /** OWNER or ENABLER */
  @Column(name = "role_type", nullable = false, length = 10)
  private String roleType;

  @ManyToOne
  @JoinColumn(name = "fk_from_person")
  @Column(name = "fk_from_person")
  private DbPerson fromPerson;

  @ManyToOne
  @JoinColumn(name = "fk_to_person")
  @Column(name = "fk_to_person")
  private DbPerson toPerson;

  @ManyToOne
  @JoinColumn(name = "fk_by_person")
  @Column(name = "fk_by_person")
  private DbPerson byPerson;

  @Column(name = "reason", nullable = false, length = 40)
  private String reason;

  @Column(name = "when_changed", nullable = false)
  private Instant whenChanged;

  public UUID getId() {
    return id;
  }

  public @NotNull DbScheduledRollout getRollout() {
    return rollout;
  }

  public void setRollout(@NotNull DbScheduledRollout rollout) {
    this.rollout = rollout;
  }

  public @NotNull String getRoleType() {
    return roleType;
  }

  public void setRoleType(@NotNull String roleType) {
    this.roleType = roleType;
  }

  public @Nullable DbPerson getFromPerson() {
    return fromPerson;
  }

  public void setFromPerson(@Nullable DbPerson fromPerson) {
    this.fromPerson = fromPerson;
  }

  public @Nullable DbPerson getToPerson() {
    return toPerson;
  }

  public void setToPerson(@Nullable DbPerson toPerson) {
    this.toPerson = toPerson;
  }

  public @Nullable DbPerson getByPerson() {
    return byPerson;
  }

  public void setByPerson(@Nullable DbPerson byPerson) {
    this.byPerson = byPerson;
  }

  public @NotNull String getReason() {
    return reason;
  }

  public void setReason(@NotNull String reason) {
    this.reason = reason;
  }

  public @NotNull Instant getWhenChanged() {
    return whenChanged;
  }

  public void setWhenChanged(@NotNull Instant whenChanged) {
    this.whenChanged = whenChanged;
  }
}
