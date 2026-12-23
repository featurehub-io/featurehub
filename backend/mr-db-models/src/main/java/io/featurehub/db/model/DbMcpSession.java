package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.DbDefault;
import io.ebean.annotation.Index;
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
 * An AI assistant's connection to FeatureHub through MCP, approved by a person. Its access and refresh tokens are
 * random and opaque (fhm_, fhmr_), and only their SHA-256 hashes are stored. A session is never deleted when it is
 * revoked, so who connected what stays on record; a clean-up job removes it later.
 */
@Entity
@Table(name = "fh_mcp_session")
@Index(unique = true, name = "idx_mcp_session_access", columnNames = {"access_token_hash"})
@Index(unique = true, name = "idx_mcp_session_refresh", columnNames = {"refresh_token_hash"})
@Index(name = "idx_mcp_session_prev_access", columnNames = {"previous_access_hash"})
@Index(name = "idx_mcp_session_prev_refresh", columnNames = {"previous_refresh_hash"})
@Index(name = "idx_mcp_session_person", columnNames = {"fk_person", "hard_expires_at"})
@Index(name = "idx_mcp_session_expires", columnNames = {"hard_expires_at"})
public class DbMcpSession extends Model {
  @Id
  private UUID id;

  /** the person the AI assistant acts as */
  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_person")
  @Column(name = "fk_person", nullable = false)
  private DbPerson person;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_organization")
  @Column(name = "fk_organization", nullable = false)
  private DbOrganization organization;

  /** the client_id the client used: a Client ID Metadata Document URL, or the signed id a registration returned */
  @Column(name = "client_id", nullable = false, length = 2000)
  private String clientId;

  /** the name the client gave itself. Never trusted: shown as unverified unless the client matched an allowlist entry */
  @Column(name = "client_name", nullable = false, length = 200)
  private String clientName;

  /** what the client was verified as, and the client policy is checked against: its metadata URL, or the https redirect host every redirect URI is on. Null when nothing was verified */
  @Column(name = "client_identifier", length = 2000)
  private String clientIdentifier;

  /** the host the authorization code was sent to */
  @Column(name = "redirect_host", nullable = false, length = 255)
  private String redirectHost;

  /** whether the redirect was https, so only that host could receive the code. A loopback or custom-scheme redirect can be received by any program on the person's machine */
  @Column(name = "redirect_verified", nullable = false)
  private boolean redirectVerified;

  /** granted scopes (read, full), separated by spaces. Each call caps them again by the person's groups */
  @Column(name = "scopes", nullable = false, length = 100)
  private String scopes;

  /** the login that approved it: local, or the identity provider's code */
  @Column(name = "login_provider", nullable = false, length = 100)
  private String loginProvider;

  /** when that login happened */
  @Column(name = "when_authenticated", nullable = false)
  private Instant whenAuthenticated;

  @Column(name = "access_token_hash", nullable = false, length = 64)
  private String accessTokenHash;

  @Column(name = "access_expires_at", nullable = false)
  private Instant accessExpiresAt;

  /** the access token before the last refresh, still accepted briefly, so calls already on their way when the client refreshed still work */
  @Column(name = "previous_access_hash", length = 64)
  private String previousAccessHash;

  @Column(name = "previous_access_until")
  private Instant previousAccessUntil;

  @Column(name = "refresh_token_hash", nullable = false, length = 64)
  private String refreshTokenHash;

  /** the refresh token before the last refresh. Presented again within a few seconds, it lost a race with its own client; after that it was stolen, and the session is revoked */
  @Column(name = "previous_refresh_hash", length = 64)
  private String previousRefreshHash;

  @Column(name = "previous_refresh_until")
  private Instant previousRefreshUntil;

  /** how many times the tokens have been refreshed */
  @DbDefault("0")
  @Column(name = "rotation", nullable = false)
  private int rotation;

  /** when the person must log in again, whatever happens. A lower mcp.session.max-ttl set later lowers it too */
  @Column(name = "hard_expires_at", nullable = false)
  private Instant hardExpiresAt;

  /** set by the server from its clock, which every expiry is measured against */
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  @Column(name = "when_last_used")
  private Instant whenLastUsed;

  @Column(name = "last_used_ip", length = 45)
  private String lastUsedIp;

  @Column(name = "when_revoked")
  private Instant whenRevoked;

  @Column(name = "who_revoked")
  private UUID whoRevoked;

  /** why it ended: REVOKED, EXPIRED, POLICY_DENIED, USER_DISABLED, REFRESH_REUSED */
  @Column(name = "revoke_reason", length = 30)
  private String revokeReason;

  /** the organisation's revocation epoch when the session was created (DbOrganization.revocationEpoch) */
  @DbDefault("0")
  @Column(name = "org_epoch", nullable = false)
  private long orgEpoch;

  /** the person's revocation epoch when the session was created (DbPerson.revocationEpoch) */
  @DbDefault("0")
  @Column(name = "member_epoch", nullable = false)
  private long memberEpoch;

  public @NotNull UUID getId() {
    return id;
  }

  public void setId(@NotNull UUID id) {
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

  public @NotNull String getClientId() {
    return clientId;
  }

  public void setClientId(@NotNull String clientId) {
    this.clientId = clientId;
  }

  public @NotNull String getClientName() {
    return clientName;
  }

  public void setClientName(@NotNull String clientName) {
    this.clientName = clientName;
  }

  public @Nullable String getClientIdentifier() {
    return clientIdentifier;
  }

  public void setClientIdentifier(@Nullable String clientIdentifier) {
    this.clientIdentifier = clientIdentifier;
  }

  public @NotNull String getRedirectHost() {
    return redirectHost;
  }

  public void setRedirectHost(@NotNull String redirectHost) {
    this.redirectHost = redirectHost;
  }

  public boolean isRedirectVerified() {
    return redirectVerified;
  }

  public void setRedirectVerified(boolean redirectVerified) {
    this.redirectVerified = redirectVerified;
  }

  public @NotNull String getScopes() {
    return scopes;
  }

  public void setScopes(@NotNull String scopes) {
    this.scopes = scopes;
  }

  public @NotNull String getLoginProvider() {
    return loginProvider;
  }

  public void setLoginProvider(@NotNull String loginProvider) {
    this.loginProvider = loginProvider;
  }

  public @NotNull Instant getWhenAuthenticated() {
    return whenAuthenticated;
  }

  public void setWhenAuthenticated(@NotNull Instant whenAuthenticated) {
    this.whenAuthenticated = whenAuthenticated;
  }

  public @NotNull String getAccessTokenHash() {
    return accessTokenHash;
  }

  public void setAccessTokenHash(@NotNull String accessTokenHash) {
    this.accessTokenHash = accessTokenHash;
  }

  public @NotNull Instant getAccessExpiresAt() {
    return accessExpiresAt;
  }

  public void setAccessExpiresAt(@NotNull Instant accessExpiresAt) {
    this.accessExpiresAt = accessExpiresAt;
  }

  public @Nullable String getPreviousAccessHash() {
    return previousAccessHash;
  }

  public void setPreviousAccessHash(@Nullable String previousAccessHash) {
    this.previousAccessHash = previousAccessHash;
  }

  public @Nullable Instant getPreviousAccessUntil() {
    return previousAccessUntil;
  }

  public void setPreviousAccessUntil(@Nullable Instant previousAccessUntil) {
    this.previousAccessUntil = previousAccessUntil;
  }

  public @NotNull String getRefreshTokenHash() {
    return refreshTokenHash;
  }

  public void setRefreshTokenHash(@NotNull String refreshTokenHash) {
    this.refreshTokenHash = refreshTokenHash;
  }

  public @Nullable String getPreviousRefreshHash() {
    return previousRefreshHash;
  }

  public void setPreviousRefreshHash(@Nullable String previousRefreshHash) {
    this.previousRefreshHash = previousRefreshHash;
  }

  public @Nullable Instant getPreviousRefreshUntil() {
    return previousRefreshUntil;
  }

  public void setPreviousRefreshUntil(@Nullable Instant previousRefreshUntil) {
    this.previousRefreshUntil = previousRefreshUntil;
  }

  public int getRotation() {
    return rotation;
  }

  public void setRotation(int rotation) {
    this.rotation = rotation;
  }

  public @NotNull Instant getHardExpiresAt() {
    return hardExpiresAt;
  }

  public void setHardExpiresAt(@NotNull Instant hardExpiresAt) {
    this.hardExpiresAt = hardExpiresAt;
  }

  public @NotNull Instant getWhenCreated() {
    return whenCreated;
  }

  public void setWhenCreated(@NotNull Instant whenCreated) {
    this.whenCreated = whenCreated;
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

  public @Nullable String getRevokeReason() {
    return revokeReason;
  }

  public void setRevokeReason(@Nullable String revokeReason) {
    this.revokeReason = revokeReason;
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
}
