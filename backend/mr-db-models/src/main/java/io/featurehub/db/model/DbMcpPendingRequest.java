package io.featurehub.db.model;

import io.ebean.Model;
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
 * An authorization request waiting for its person to log in and approve it. It is in the database because the login
 * may finish on a different server than the one that started it. The browser that started it must finish it: the
 * login's own nonce (OAuth), or the SAML request id and a cookie, find it again.
 */
@Entity
@Table(name = "fh_mcp_pending_request")
@Index(name = "idx_mcp_pending_expires", columnNames = {"when_expires"})
@Index(name = "idx_mcp_pending_nonce", columnNames = {"login_nonce"})
@Index(name = "idx_mcp_pending_saml", columnNames = {"saml_request_id"})
public class DbMcpPendingRequest extends Model {
  @Id
  private UUID id;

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

  @Column(name = "redirect_uri", nullable = false, length = 2000)
  private String redirectUri;

  @Column(name = "code_challenge", nullable = false, length = 128)
  private String codeChallenge;

  /** the scopes the client asked for, before anything caps them */
  @Column(name = "scopes", nullable = false, length = 100)
  private String scopes;

  /** the client's state, returned with the code */
  @Column(name = "state", length = 1000)
  private String state;

  @Column(name = "resource_uri", length = 2000)
  private String resource;

  /** the OAuth login's nonce, which only the browser that started it holds a cookie for */
  @Column(name = "login_nonce", length = 100)
  private String loginNonce;

  /** the SAML AuthnRequest ID, which the response must answer */
  @Column(name = "saml_request_id", length = 255)
  private String samlRequestId;

  /** who logged in, once they have */
  @Column(name = "person_id")
  private UUID personId;

  @Column(name = "login_provider", length = 100)
  private String loginProvider;

  @Column(name = "when_authenticated")
  private Instant whenAuthenticated;

  /** the single-use token the consent form must send back */
  @Column(name = "consent_token_hash", length = 64)
  private String consentTokenHash;

  @WhenCreated
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  @Column(name = "when_expires", nullable = false)
  private Instant whenExpires;

  /** when it was approved or refused, after which it can't be used again */
  @Column(name = "when_completed")
  private Instant whenCompleted;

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

  public @NotNull String getScopes() {
    return scopes;
  }

  public void setScopes(@NotNull String scopes) {
    this.scopes = scopes;
  }

  public @Nullable String getState() {
    return state;
  }

  public void setState(@Nullable String state) {
    this.state = state;
  }

  public @Nullable String getResource() {
    return resource;
  }

  public void setResource(@Nullable String resource) {
    this.resource = resource;
  }

  public @Nullable String getLoginNonce() {
    return loginNonce;
  }

  public void setLoginNonce(@Nullable String loginNonce) {
    this.loginNonce = loginNonce;
  }

  public @Nullable String getSamlRequestId() {
    return samlRequestId;
  }

  public void setSamlRequestId(@Nullable String samlRequestId) {
    this.samlRequestId = samlRequestId;
  }

  public @Nullable UUID getPersonId() {
    return personId;
  }

  public void setPersonId(@Nullable UUID personId) {
    this.personId = personId;
  }

  public @Nullable String getLoginProvider() {
    return loginProvider;
  }

  public void setLoginProvider(@Nullable String loginProvider) {
    this.loginProvider = loginProvider;
  }

  public @Nullable Instant getWhenAuthenticated() {
    return whenAuthenticated;
  }

  public void setWhenAuthenticated(@Nullable Instant whenAuthenticated) {
    this.whenAuthenticated = whenAuthenticated;
  }

  public @Nullable String getConsentTokenHash() {
    return consentTokenHash;
  }

  public void setConsentTokenHash(@Nullable String consentTokenHash) {
    this.consentTokenHash = consentTokenHash;
  }

  public @NotNull Instant getWhenCreated() {
    return whenCreated;
  }

  public @NotNull Instant getWhenExpires() {
    return whenExpires;
  }

  public void setWhenExpires(@NotNull Instant whenExpires) {
    this.whenExpires = whenExpires;
  }

  public @Nullable Instant getWhenCompleted() {
    return whenCompleted;
  }

  public void setWhenCompleted(@Nullable Instant whenCompleted) {
    this.whenCompleted = whenCompleted;
  }
}
