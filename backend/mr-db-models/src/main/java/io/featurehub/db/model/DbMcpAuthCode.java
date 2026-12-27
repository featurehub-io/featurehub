package io.featurehub.db.model;

import io.ebean.Model;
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
 * An authorization code, issued when a person approves a client, and exchanged once for a session. Only the code's
 * SHA-256 hash is stored, and redeeming it is one conditional update, so two exchanges at once can't both succeed.
 */
@Entity
@Table(name = "fh_mcp_auth_code")
@Index(name = "idx_mcp_auth_code_expires", columnNames = {"when_expires"})
public class DbMcpAuthCode extends Model {
  @Id
  @Column(name = "code_hash", length = 64)
  private String codeHash;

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

  /** the redirect_uri of the authorization request: the token request must send the same one */
  @Column(name = "redirect_uri", nullable = false, length = 2000)
  private String redirectUri;

  /** the PKCE S256 challenge */
  @Column(name = "code_challenge", nullable = false, length = 128)
  private String codeChallenge;

  /** the resource (RFC 8707) the client asked for */
  @Column(name = "resource_uri", length = 2000)
  private String resource;

  /** granted scopes (read, full), separated by spaces. Each call caps them again by the person's groups */
  @Column(name = "scopes", nullable = false, length = 100)
  private String scopes;

  /** the login that approved it: local, or the identity provider's code */
  @Column(name = "login_provider", nullable = false, length = 100)
  private String loginProvider;

  /** when that login happened */
  @Column(name = "when_authenticated", nullable = false)
  private Instant whenAuthenticated;

  @Column(name = "when_expires", nullable = false)
  private Instant whenExpires;

  @Column(name = "when_redeemed")
  private Instant whenRedeemed;

  /** the session it was exchanged for: a second exchange revokes it, as the code was stolen */
  @Column(name = "session_id")
  private UUID sessionId;

  public @NotNull String getCodeHash() {
    return codeHash;
  }

  public void setCodeHash(@NotNull String codeHash) {
    this.codeHash = codeHash;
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

  public @NotNull String getRedirectUri() {
    return redirectUri;
  }

  public void setRedirectUri(@NotNull String redirectUri) {
    this.redirectUri = redirectUri;
  }

  public @NotNull String getCodeChallenge() {
    return codeChallenge;
  }

  public void setCodeChallenge(@NotNull String codeChallenge) {
    this.codeChallenge = codeChallenge;
  }

  public @Nullable String getResource() {
    return resource;
  }

  public void setResource(@Nullable String resource) {
    this.resource = resource;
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

  public @NotNull Instant getWhenExpires() {
    return whenExpires;
  }

  public void setWhenExpires(@NotNull Instant whenExpires) {
    this.whenExpires = whenExpires;
  }

  public @Nullable Instant getWhenRedeemed() {
    return whenRedeemed;
  }

  public void setWhenRedeemed(@Nullable Instant whenRedeemed) {
    this.whenRedeemed = whenRedeemed;
  }

  public @Nullable UUID getSessionId() {
    return sessionId;
  }

  public void setSessionId(@Nullable UUID sessionId) {
    this.sessionId = sessionId;
  }
}
