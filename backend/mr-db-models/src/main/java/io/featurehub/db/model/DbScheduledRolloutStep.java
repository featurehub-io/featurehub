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
 * The change to a target at a point.
 */
@Entity
@Table(name = "fh_sched_rollout_step")
@Index(unique = true, name = "idx_sched_ro_step_unique", columnNames = {"fk_target_id", "at_point"})
public class DbScheduledRolloutStep extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_target_id")
  @Column(name = "fk_target_id", nullable = false)
  private DbScheduledRolloutTarget target;

  /** a whole minute */
  @Column(name = "at_point", nullable = false)
  private Instant atPoint;

  /** JSON: each field it sets, as an object with a set, which can be null */
  @Lob
  @Column(name = "changes", nullable = false)
  private String changes;

  /** the upstream's point it came from */
  @Column(name = "upstream_point")
  private Instant upstreamPoint;

  public UUID getId() {
    return id;
  }

  public @NotNull DbScheduledRolloutTarget getTarget() {
    return target;
  }

  public void setTarget(@NotNull DbScheduledRolloutTarget target) {
    this.target = target;
  }

  public @NotNull Instant getAtPoint() {
    return atPoint;
  }

  public void setAtPoint(@NotNull Instant atPoint) {
    this.atPoint = atPoint;
  }

  public @NotNull String getChanges() {
    return changes;
  }

  public void setChanges(@NotNull String changes) {
    this.changes = changes;
  }

  public @Nullable Instant getUpstreamPoint() {
    return upstreamPoint;
  }

  public void setUpstreamPoint(@Nullable Instant upstreamPoint) {
    this.upstreamPoint = upstreamPoint;
  }
}
