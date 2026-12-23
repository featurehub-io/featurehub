package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.DbDefault;
import io.ebean.annotation.Formula;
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
import java.util.UUID;

/**
 * A personal access token. Only the SHA-256 hash of the token is stored, never the token itself, so the value can't
 * be recovered from the database. A token is never deleted when it is revoked, so who had which token stays on
 * record; a clean-up job removes it later.
 */
@Entity
@Table(name = "fh_personal_access_token")
@Index(unique = true, name = "idx_pat_hash", columnNames = {"token_hash"})
@Index(name = "idx_pat_person_expires", columnNames = {"fk_person", "when_expires"})
@Index(name = "idx_pat_expires", columnNames = {"when_expires"})
public class DbPersonalAccessToken extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_person")
  @Column(name = "fk_person", nullable = false)
  private DbPerson person;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_organization")
  @Column(name = "fk_organization", nullable = false)
  private DbOrganization organization;

  @Column(name = "name", nullable = false, length = 100)
  private String name;

  @Column(name = "token_hash", nullable = false, length = 64)
  private String tokenHash;

  @Column(name = "token_hint", nullable = false, length = 12)
  private String tokenHint;

  /**
   * The token's scopes: names separated by spaces, as OAuth writes them (`read`, `full`). Plain text, never an enum,
   * so the database has no constraint on the values and a new scope needs no migration.
   */
  @Column(name = "scopes", nullable = false, length = 500)
  private String scopes;

  /**
   * An admin service account token from before personal access tokens, moved here. It has no prefix or checksum.
   */
  @DbDefault("false")
  @Column(name = "legacy", nullable = false)
  private boolean legacy;

  @WhenCreated
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  @Column(name = "when_expires", nullable = false)
  private Instant whenExpires;

  @Column(name = "when_last_used")
  private Instant whenLastUsed;

  @Column(name = "last_used_ip", length = 45)
  private String lastUsedIp;

  @Column(name = "when_revoked")
  private Instant whenRevoked;

  @Column(name = "who_revoked")
  private UUID whoRevoked;

  /** the organisation's revocation epoch when the token was created (DbOrganization.revocationEpoch) */
  @DbDefault("0")
  @Column(name = "org_epoch", nullable = false)
  private long orgEpoch;

  /** the owner's revocation epoch when the token was created (DbPerson.revocationEpoch) */
  @DbDefault("0")
  @Column(name = "member_epoch", nullable = false)
  private long memberEpoch;

  /**
   * 1 when the owner is in a live group of the token's organisation, else 0. It is not a column: it is read with the
   * token, so checking a token is one statement. CASE WHEN EXISTS, as every supported database accepts it in a select.
   */
  @Formula(select = "(case when exists (select 1 from fh_person_group_link gl join fh_group g on g.id = gl.fk_group_id"
    + " where gl.fk_person_id = ${ta}.fk_person and g.fk_organization_id = ${ta}.fk_organization"
    + " and g.when_archived is null) then 1 else 0 end)")
  private Integer ownerInAnyGroup;

  public DbPersonalAccessToken() {
  }

  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public @NotNull DbPerson getPerson() {
    return person;
  }

  public void setPerson(@NotNull DbPerson person) {
    this.person = person;
  }

  public @NotNull DbOrganization getOrganization() {
    return organization;
  }

  public void setOrganization(@NotNull DbOrganization organization) {
    this.organization = organization;
  }

  public @NotNull String getName() {
    return name;
  }

  public void setName(@NotNull String name) {
    this.name = name;
  }

  public @NotNull String getTokenHash() {
    return tokenHash;
  }

  public void setTokenHash(@NotNull String tokenHash) {
    this.tokenHash = tokenHash;
  }

  public @NotNull String getTokenHint() {
    return tokenHint;
  }

  public void setTokenHint(@NotNull String tokenHint) {
    this.tokenHint = tokenHint;
  }

  public @NotNull String getScopes() {
    return scopes;
  }

  public void setScopes(@NotNull String scopes) {
    this.scopes = scopes;
  }

  public boolean isLegacy() {
    return legacy;
  }

  public void setLegacy(boolean legacy) {
    this.legacy = legacy;
  }

  public Instant getWhenCreated() {
    return whenCreated;
  }

  public @NotNull Instant getWhenExpires() {
    return whenExpires;
  }

  public void setWhenExpires(@NotNull Instant whenExpires) {
    this.whenExpires = whenExpires;
  }

  public @Nullable Instant getWhenLastUsed() {
    return whenLastUsed;
  }

  public void setWhenLastUsed(@Nullable Instant whenLastUsed) {
    this.whenLastUsed = whenLastUsed;
  }

  public @Nullable String getLastUsedIp() {
    return lastUsedIp;
  }

  public void setLastUsedIp(@Nullable String lastUsedIp) {
    this.lastUsedIp = lastUsedIp;
  }

  public @Nullable Instant getWhenRevoked() {
    return whenRevoked;
  }

  public void setWhenRevoked(@Nullable Instant whenRevoked) {
    this.whenRevoked = whenRevoked;
  }

  public @Nullable UUID getWhoRevoked() {
    return whoRevoked;
  }

  public void setWhoRevoked(@Nullable UUID whoRevoked) {
    this.whoRevoked = whoRevoked;
  }

  public long getOrgEpoch() {
    return orgEpoch;
  }

  public void setOrgEpoch(long orgEpoch) {
    this.orgEpoch = orgEpoch;
  }

  public long getMemberEpoch() {
    return memberEpoch;
  }

  public void setMemberEpoch(long memberEpoch) {
    this.memberEpoch = memberEpoch;
  }

  /** whether the owner is in a live group of the token's organisation, when the query read it */
  public boolean isOwnerInAnyGroup() {
    return ownerInAnyGroup != null && ownerInAnyGroup > 0;
  }
}
