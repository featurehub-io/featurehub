package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.DbDefault;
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
 * A token an identity provider uses to manage the organisation's people through SCIM. It belongs to the organisation,
 * not to a person. Only the SHA-256 hash of the token is stored, never the token itself. A revoked token is kept, so
 * who had which token stays on record.
 */
@Entity
@Table(name = "fh_scim_token")
@Index(unique = true, name = "idx_scim_token_hash", columnNames = {"token_hash"})
@Index(name = "idx_scim_token_org", columnNames = {"fk_organization", "when_expires"})
public class DbScimToken extends Model {
  @Id
  private UUID id;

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

  @WhenCreated
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  /** the superuser who created it */
  @Column(name = "who_created")
  private UUID whoCreated;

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

  public @NotNull UUID getId() {
    return id;
  }

  public void setId(@NotNull UUID id) {
    this.id = id;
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

  public @NotNull Instant getWhenCreated() {
    return whenCreated;
  }

  public @Nullable UUID getWhoCreated() {
    return whoCreated;
  }

  public void setWhoCreated(@Nullable UUID whoCreated) {
    this.whoCreated = whoCreated;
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
}
