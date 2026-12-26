package io.featurehub.db.model;

import io.ebean.annotation.Index;
import io.featurehub.mr.model.ScheduledRolloutArchiveReason;
import io.featurehub.mr.model.ScheduledRolloutPauseReason;
import io.featurehub.mr.model.ScheduledRolloutStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Changes to a set of feature values in one environment that are made at set times. This is the header: what it covers
 * and changes is in {@link DbScheduledRolloutFeatureValue}, {@link DbScheduledRolloutTarget} and
 * {@link DbScheduledRolloutStep}, and what it has done in {@link DbScheduledRolloutTick} and
 * {@link DbScheduledRolloutChange}.
 */
@Entity
@Table(name = "fh_sched_rollout")
@Index(name = "idx_sched_ro_env", columnNames = {"fk_environment_id", "archived_at"})
@Index(name = "idx_sched_ro_status", columnNames = {"status", "archived_at"})
@Index(name = "idx_sched_ro_owner", columnNames = {"fk_owner"})
@Index(name = "idx_sched_ro_enabler", columnNames = {"fk_enabled_by"})
@Index(name = "idx_sched_ro_notices", columnNames = {"notices_due"})
public class DbScheduledRollout extends DbVersionedBase {
  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_environment_id")
  @Column(name = "fk_environment_id", nullable = false)
  private DbEnvironment environment;

  /** the environment's organisation, copied here so work outside a request can find it */
  @Column(name = "fk_organization_id", nullable = false)
  private UUID organizationId;

  @Column(name = "name", nullable = false, length = 120)
  private String name;

  @Column(name = "description", length = 1000)
  private String description;

  /** the IANA zone its times were picked in, for showing them only */
  @Column(name = "time_zone", nullable = false, length = 60)
  private String timeZone;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 30)
  private ScheduledRolloutStatus status;

  @Column(name = "paused_at")
  private Instant pausedAt;

  /** kept on a cancelled one that was stepped back, which can't catch up when it is resumed */
  @Enumerated(EnumType.STRING)
  @Column(name = "pause_reason", length = 30)
  private ScheduledRolloutPauseReason pauseReason;

  /** who controls access to it */
  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_owner")
  @Column(name = "fk_owner", nullable = false)
  private DbPerson owner;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_created_by")
  @Column(name = "fk_created_by", nullable = false)
  private DbPerson createdBy;

  /** who is rolling it out: the changes are made in their name, and checked against their permissions */
  @ManyToOne
  @JoinColumn(name = "fk_enabled_by")
  @Column(name = "fk_enabled_by")
  private DbPerson enabledBy;

  @ManyToOne
  @JoinColumn(name = "fk_who_updated")
  @Column(name = "fk_who_updated")
  private DbPerson whoUpdated;

  /** the one it was created from, kept when the link to it is severed */
  @ManyToOne
  @JoinColumn(name = "fk_copied_from")
  @Column(name = "fk_copied_from")
  private DbScheduledRollout copiedFrom;

  /** the one it takes changes from */
  @ManyToOne
  @JoinColumn(name = "fk_upstream")
  @Column(name = "fk_upstream")
  private DbScheduledRollout upstream;

  /** goes up when what it changes does */
  @Column(name = "config_revision", nullable = false)
  private long configRevision = 1;

  /** the upstream's revision last taken or skipped */
  @Column(name = "upstream_revision")
  private Long upstreamRevision;

  /** the last point applied, or null before the first */
  @Column(name = "position_at")
  private Instant positionAt;

  /** goes up at each step back, so the runs after it are new ones */
  @Column(name = "generation", nullable = false)
  private long generation = 0;

  /** goes up when a person or a pause changes what should run. A run stops when it isn't what it was as it started */
  @Column(name = "run_revision", nullable = false)
  private long runRevision = 0;

  /** orders the changes it has made */
  @Column(name = "change_count", nullable = false)
  private long changeCount = 0;

  @Column(name = "enabled_at")
  private Instant enabledAt;

  @Column(name = "completed_at")
  private Instant completedAt;

  @Column(name = "cancelled_at")
  private Instant cancelledAt;

  @Column(name = "archived_at")
  private Instant archivedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "archive_reason", length = 30)
  private ScheduledRolloutArchiveReason archiveReason;

  @Enumerated(EnumType.STRING)
  @Column(name = "status_when_archived", length = 30)
  private ScheduledRolloutStatus statusWhenArchived;

  @Column(name = "unarchived_at")
  private Instant unarchivedAt;

  /** JSON: what needs attention */
  @Lob
  @Column(name = "problems")
  private String problems;

  /** the notifications of starting and completing still to write */
  @Column(name = "notice_events", length = 100)
  private String noticeEvents;

  /** when its notifications have to be brought up to date, if whoever changed it hasn't */
  @Column(name = "notices_due")
  private Instant noticesDue;

  /** whose name to lock its feature values again in, while there are any to lock */
  @ManyToOne
  @JoinColumn(name = "fk_relock_by")
  @Column(name = "fk_relock_by")
  private DbPerson relockBy;

  public @NotNull DbEnvironment getEnvironment() {
    return environment;
  }

  public void setEnvironment(@NotNull DbEnvironment environment) {
    this.environment = environment;
  }

  public @NotNull UUID getOrganizationId() {
    return organizationId;
  }

  public void setOrganizationId(@NotNull UUID organizationId) {
    this.organizationId = organizationId;
  }

  public @NotNull String getName() {
    return name;
  }

  public void setName(@NotNull String name) {
    this.name = name;
  }

  public @Nullable String getDescription() {
    return description;
  }

  public void setDescription(@Nullable String description) {
    this.description = description;
  }

  public @NotNull String getTimeZone() {
    return timeZone;
  }

  public void setTimeZone(@NotNull String timeZone) {
    this.timeZone = timeZone;
  }

  public @NotNull ScheduledRolloutStatus getStatus() {
    return status;
  }

  public void setStatus(@NotNull ScheduledRolloutStatus status) {
    this.status = status;
  }

  public @Nullable Instant getPausedAt() {
    return pausedAt;
  }

  public void setPausedAt(@Nullable Instant pausedAt) {
    this.pausedAt = pausedAt;
  }

  public @Nullable ScheduledRolloutPauseReason getPauseReason() {
    return pauseReason;
  }

  public void setPauseReason(@Nullable ScheduledRolloutPauseReason pauseReason) {
    this.pauseReason = pauseReason;
  }

  public @NotNull DbPerson getOwner() {
    return owner;
  }

  public void setOwner(@NotNull DbPerson owner) {
    this.owner = owner;
  }

  public @NotNull DbPerson getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(@NotNull DbPerson createdBy) {
    this.createdBy = createdBy;
  }

  public @Nullable DbPerson getEnabledBy() {
    return enabledBy;
  }

  public void setEnabledBy(@Nullable DbPerson enabledBy) {
    this.enabledBy = enabledBy;
  }

  public @Nullable DbPerson getWhoUpdated() {
    return whoUpdated;
  }

  public void setWhoUpdated(@Nullable DbPerson whoUpdated) {
    this.whoUpdated = whoUpdated;
  }

  public @Nullable DbScheduledRollout getCopiedFrom() {
    return copiedFrom;
  }

  public void setCopiedFrom(@Nullable DbScheduledRollout copiedFrom) {
    this.copiedFrom = copiedFrom;
  }

  public @Nullable DbScheduledRollout getUpstream() {
    return upstream;
  }

  public void setUpstream(@Nullable DbScheduledRollout upstream) {
    this.upstream = upstream;
  }

  public long getConfigRevision() {
    return configRevision;
  }

  public void setConfigRevision(long configRevision) {
    this.configRevision = configRevision;
  }

  public @Nullable Long getUpstreamRevision() {
    return upstreamRevision;
  }

  public void setUpstreamRevision(@Nullable Long upstreamRevision) {
    this.upstreamRevision = upstreamRevision;
  }

  public @Nullable Instant getPositionAt() {
    return positionAt;
  }

  public void setPositionAt(@Nullable Instant positionAt) {
    this.positionAt = positionAt;
  }

  public long getGeneration() {
    return generation;
  }

  public void setGeneration(long generation) {
    this.generation = generation;
  }

  public long getRunRevision() {
    return runRevision;
  }

  public void setRunRevision(long runRevision) {
    this.runRevision = runRevision;
  }

  public long getChangeCount() {
    return changeCount;
  }

  public void setChangeCount(long changeCount) {
    this.changeCount = changeCount;
  }

  public @Nullable Instant getEnabledAt() {
    return enabledAt;
  }

  public void setEnabledAt(@Nullable Instant enabledAt) {
    this.enabledAt = enabledAt;
  }

  public @Nullable Instant getCompletedAt() {
    return completedAt;
  }

  public void setCompletedAt(@Nullable Instant completedAt) {
    this.completedAt = completedAt;
  }

  public @Nullable Instant getCancelledAt() {
    return cancelledAt;
  }

  public void setCancelledAt(@Nullable Instant cancelledAt) {
    this.cancelledAt = cancelledAt;
  }

  public @Nullable Instant getArchivedAt() {
    return archivedAt;
  }

  public void setArchivedAt(@Nullable Instant archivedAt) {
    this.archivedAt = archivedAt;
  }

  public @Nullable ScheduledRolloutArchiveReason getArchiveReason() {
    return archiveReason;
  }

  public void setArchiveReason(@Nullable ScheduledRolloutArchiveReason archiveReason) {
    this.archiveReason = archiveReason;
  }

  public @Nullable ScheduledRolloutStatus getStatusWhenArchived() {
    return statusWhenArchived;
  }

  public void setStatusWhenArchived(@Nullable ScheduledRolloutStatus statusWhenArchived) {
    this.statusWhenArchived = statusWhenArchived;
  }

  public @Nullable Instant getUnarchivedAt() {
    return unarchivedAt;
  }

  public void setUnarchivedAt(@Nullable Instant unarchivedAt) {
    this.unarchivedAt = unarchivedAt;
  }

  public @Nullable String getProblems() {
    return problems;
  }

  public void setProblems(@Nullable String problems) {
    this.problems = problems;
  }

  public @Nullable String getNoticeEvents() {
    return noticeEvents;
  }

  public void setNoticeEvents(@Nullable String noticeEvents) {
    this.noticeEvents = noticeEvents;
  }

  public @Nullable Instant getNoticesDue() {
    return noticesDue;
  }

  public void setNoticesDue(@Nullable Instant noticesDue) {
    this.noticesDue = noticesDue;
  }

  public @Nullable DbPerson getRelockBy() {
    return relockBy;
  }

  public void setRelockBy(@Nullable DbPerson relockBy) {
    this.relockBy = relockBy;
  }
}
