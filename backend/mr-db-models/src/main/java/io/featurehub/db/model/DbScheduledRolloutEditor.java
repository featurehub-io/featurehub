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
 * Someone the owner lets edit a scheduled rollout.
 */
@Entity
@Table(name = "fh_sched_rollout_editor")
@Index(unique = true, name = "idx_sched_ro_editor_unique", columnNames = {"fk_rollout_id", "fk_person_id"})
@Index(name = "idx_sched_ro_editor_person", columnNames = {"fk_person_id"})
public class DbScheduledRolloutEditor extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_rollout_id")
  @Column(name = "fk_rollout_id", nullable = false)
  private DbScheduledRollout rollout;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_person_id")
  @Column(name = "fk_person_id", nullable = false)
  private DbPerson person;

  @ManyToOne
  @JoinColumn(name = "fk_added_by")
  @Column(name = "fk_added_by")
  private DbPerson addedBy;

  @Column(name = "when_added", nullable = false)
  private Instant whenAdded;

  public UUID getId() {
    return id;
  }

  public @NotNull DbScheduledRollout getRollout() {
    return rollout;
  }

  public void setRollout(@NotNull DbScheduledRollout rollout) {
    this.rollout = rollout;
  }

  public @NotNull DbPerson getPerson() {
    return person;
  }

  public void setPerson(@NotNull DbPerson person) {
    this.person = person;
  }

  public @Nullable DbPerson getAddedBy() {
    return addedBy;
  }

  public void setAddedBy(@Nullable DbPerson addedBy) {
    this.addedBy = addedBy;
  }

  public @NotNull Instant getWhenAdded() {
    return whenAdded;
  }

  public void setWhenAdded(@NotNull Instant whenAdded) {
    this.whenAdded = whenAdded;
  }
}
