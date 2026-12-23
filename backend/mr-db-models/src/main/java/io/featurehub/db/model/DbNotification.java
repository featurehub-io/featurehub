package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.DbJson;
import io.ebean.annotation.Index;
import io.ebean.annotation.WhenCreated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Something the admin app shows to the people who need to act on it, such as a token about to expire. It is addressed
 * to an audience: one person, the admins of a portfolio, or the superadmins of the organisation. Role audiences are
 * resolved when someone reads their notifications, so nothing needs copying when roles change. The message isn't
 * stored: the admin app renders `code` and `params` in the reader's language.
 */
@Entity
@Table(name = "fh_notification")
@Index(unique = true, name = "idx_notification_dedupe", columnNames = {"dedupe_key"})
@Index(name = "idx_notification_person", columnNames = {"fk_person", "when_resolved"})
@Index(name = "idx_notification_portfolio", columnNames = {"fk_portfolio", "when_resolved"})
@Index(name = "idx_notification_org", columnNames = {"fk_organization", "audience", "when_resolved"})
@Index(name = "idx_notification_subject", columnNames = {"subject_id"})
public class DbNotification extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_organization")
  @Column(name = "fk_organization", nullable = false)
  private DbOrganization organization;

  /** PERSON, PORTFOLIO_ADMIN or SUPERADMIN: plain text, so a new audience needs no migration */
  @Column(name = "audience", nullable = false, length = 30)
  private String audience;

  /** the person, for the PERSON audience */
  @ManyToOne
  @JoinColumn(name = "fk_person")
  @Column(name = "fk_person")
  private DbPerson person;

  /** the portfolio, for the PORTFOLIO_ADMIN audience */
  @ManyToOne
  @JoinColumn(name = "fk_portfolio")
  @Column(name = "fk_portfolio")
  private DbPortfolio portfolio;

  /** what happened, such as token.expiring: the admin app's message for it */
  @Column(name = "code", nullable = false, length = 100)
  private String code;

  /** INFO or WARNING */
  @Column(name = "severity", nullable = false, length = 20)
  private String severity;

  /** what it is about, such as PAT */
  @Column(name = "subject_type", nullable = false, length = 30)
  private String subjectType;

  @Column(name = "subject_id", nullable = false)
  private UUID subjectId;

  /** the values the message needs, such as the token's name, hint and expiry */
  @DbJson
  @Column(name = "params", length = 2000)
  private Map<String, String> params;

  /** stops a notification being written twice, by a rerun or by two servers at once */
  @Column(name = "dedupe_key", nullable = false, length = 255)
  private String dedupeKey;

  @WhenCreated
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  /** set when its subject no longer needs attention: the token was revoked, rotated or removed */
  @Column(name = "when_resolved")
  private Instant whenResolved;

  public DbNotification() {
  }

  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public @NotNull DbOrganization getOrganization() {
    return organization;
  }

  public void setOrganization(@NotNull DbOrganization organization) {
    this.organization = organization;
  }

  public @NotNull String getAudience() {
    return audience;
  }

  public void setAudience(@NotNull String audience) {
    this.audience = audience;
  }

  public @Nullable DbPerson getPerson() {
    return person;
  }

  public void setPerson(@Nullable DbPerson person) {
    this.person = person;
  }

  public @Nullable DbPortfolio getPortfolio() {
    return portfolio;
  }

  public void setPortfolio(@Nullable DbPortfolio portfolio) {
    this.portfolio = portfolio;
  }

  public @NotNull String getCode() {
    return code;
  }

  public void setCode(@NotNull String code) {
    this.code = code;
  }

  public @NotNull String getSeverity() {
    return severity;
  }

  public void setSeverity(@NotNull String severity) {
    this.severity = severity;
  }

  public @NotNull String getSubjectType() {
    return subjectType;
  }

  public void setSubjectType(@NotNull String subjectType) {
    this.subjectType = subjectType;
  }

  public @NotNull UUID getSubjectId() {
    return subjectId;
  }

  public void setSubjectId(@NotNull UUID subjectId) {
    this.subjectId = subjectId;
  }

  public @Nullable Map<String, String> getParams() {
    return params;
  }

  public void setParams(@Nullable Map<String, String> params) {
    this.params = params;
  }

  public @NotNull String getDedupeKey() {
    return dedupeKey;
  }

  public void setDedupeKey(@NotNull String dedupeKey) {
    this.dedupeKey = dedupeKey;
  }

  public Instant getWhenCreated() {
    return whenCreated;
  }

  public @Nullable Instant getWhenResolved() {
    return whenResolved;
  }

  public void setWhenResolved(@Nullable Instant whenResolved) {
    this.whenResolved = whenResolved;
  }
}
