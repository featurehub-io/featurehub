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
 * Each time a scheduled rollout's link to the one it was created from was made, used, skipped or severed.
 */
@Entity
@Table(name = "fh_sched_rollout_up_hist")
@Index(name = "idx_sched_ro_up_hist", columnNames = {"fk_rollout_id"})
public class DbScheduledRolloutUpstreamHistory extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_rollout_id")
  @Column(name = "fk_rollout_id", nullable = false)
  private DbScheduledRollout rollout;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_upstream")
  @Column(name = "fk_upstream", nullable = false)
  private DbScheduledRollout upstream;

  /** LINKED, PULLED, SKIPPED or SEVERED */
  @Column(name = "link_action", nullable = false, length = 10)
  private String linkAction;

  @Column(name = "upstream_revision")
  private Long upstreamRevision;

  @ManyToOne
  @JoinColumn(name = "fk_by_person")
  @Column(name = "fk_by_person")
  private DbPerson byPerson;

  @Column(name = "when_done", nullable = false)
  private Instant whenDone;

  /** JSON: what was changed and left out */
  @Lob
  @Column(name = "summary")
  private String summary;

  public UUID getId() {
    return id;
  }

  public @NotNull DbScheduledRollout getRollout() {
    return rollout;
  }

  public void setRollout(@NotNull DbScheduledRollout rollout) {
    this.rollout = rollout;
  }

  public @NotNull DbScheduledRollout getUpstream() {
    return upstream;
  }

  public void setUpstream(@NotNull DbScheduledRollout upstream) {
    this.upstream = upstream;
  }

  public @NotNull String getLinkAction() {
    return linkAction;
  }

  public void setLinkAction(@NotNull String linkAction) {
    this.linkAction = linkAction;
  }

  public @Nullable Long getUpstreamRevision() {
    return upstreamRevision;
  }

  public void setUpstreamRevision(@Nullable Long upstreamRevision) {
    this.upstreamRevision = upstreamRevision;
  }

  public @Nullable DbPerson getByPerson() {
    return byPerson;
  }

  public void setByPerson(@Nullable DbPerson byPerson) {
    this.byPerson = byPerson;
  }

  public @NotNull Instant getWhenDone() {
    return whenDone;
  }

  public void setWhenDone(@NotNull Instant whenDone) {
    this.whenDone = whenDone;
  }

  public @Nullable String getSummary() {
    return summary;
  }

  public void setSummary(@Nullable String summary) {
    this.summary = summary;
  }
}
