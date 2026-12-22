package io.featurehub.mr.auth;

import io.featurehub.db.api.ActiveMcpSession;
import io.featurehub.db.api.tokens.AccessTokenKind;
import io.featurehub.mr.model.Person;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public class SessionToken {
  public Person person;
  public Instant lastSeen;
  public String sessionToken;
  /**
   * null for an interactive session, otherwise the kind of token the request was made with
   */
  public @Nullable AccessTokenKind kind;
  /**
   * what the token may do; null for an interactive session, which may do anything the person may
   */
  public @Nullable Set<String> scopes;
  /**
   * the token's id, for a token that isn't a session
   */
  public @Nullable UUID tokenId;
  /**
   * the token's name, for a token that isn't a session
   */
  public @Nullable String tokenName;
  /**
   * when the token expires, for a token that isn't a session
   */
  public @Nullable Instant expiresAt;
  /**
   * the organisation the token was created in, for a token that isn't a session
   */
  public @Nullable UUID organisationId;
  /**
   * whether the owner is in at least one group of the token's organisation. Only known for a token that isn't a
   * session.
   */
  public boolean ownerInAnyGroup;
  /**
   * the MCP session, for an MCP access token: its client, and the organisation's MCP settings it was checked against
   */
  public @Nullable ActiveMcpSession mcpSession;

  private SessionToken(Builder builder) {
    person = builder.person;
    lastSeen = builder.lastSeen;
    sessionToken = builder.sessionToken;
    kind = builder.kind;
    scopes = builder.scopes;
    tokenId = builder.tokenId;
    tokenName = builder.tokenName;
    expiresAt = builder.expiresAt;
    organisationId = builder.organisationId;
    ownerInAnyGroup = builder.ownerInAnyGroup;
    mcpSession = builder.mcpSession;
  }

  /**
   * true for an interactive session, false for any kind of token
   */
  public boolean isSession() {
    return kind == null;
  }

  public static final class Builder {
    private Person person;
    private Instant lastSeen;
    private String sessionToken;
    private AccessTokenKind kind;
    private Set<String> scopes;
    private UUID tokenId;
    private String tokenName;
    private Instant expiresAt;
    private UUID organisationId;
    private boolean ownerInAnyGroup;
    private ActiveMcpSession mcpSession;

    public Builder() {
    }

    public Builder person(Person val) {
      person = val;
      return this;
    }

    public Builder lastSeen(Instant val) {
      lastSeen = val;
      return this;
    }

    public Builder sessionToken(String val) {
      sessionToken = val;
      return this;
    }

    public Builder kind(AccessTokenKind val) {
      kind = val;
      return this;
    }

    public Builder scopes(Set<String> val) {
      scopes = val;
      return this;
    }

    public Builder tokenId(UUID val) {
      tokenId = val;
      return this;
    }

    public Builder tokenName(String val) {
      tokenName = val;
      return this;
    }

    public Builder expiresAt(Instant val) {
      expiresAt = val;
      return this;
    }

    public Builder organisationId(UUID val) {
      organisationId = val;
      return this;
    }

    public Builder ownerInAnyGroup(boolean val) {
      ownerInAnyGroup = val;
      return this;
    }

    public Builder mcpSession(ActiveMcpSession val) {
      mcpSession = val;
      return this;
    }

    public SessionToken build() {
      return new SessionToken(this);
    }
  }
}
