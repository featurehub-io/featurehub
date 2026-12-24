package io.featurehub.mr.auth;

import io.featurehub.db.api.ActivePersonalAccessToken;
import io.featurehub.db.api.DBLoginSession;
import io.featurehub.db.api.McpSessionApi;
import io.featurehub.db.api.McpSessionCheck;
import io.featurehub.db.api.PersonalAccessTokenApi;
import io.featurehub.db.api.tokens.AccessTokenKind;
import io.featurehub.db.api.SessionApi;
import io.featurehub.mr.model.Person;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.SecurityContext;
import org.apache.commons.lang3.RandomStringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

import java.time.Instant;

public class DatabaseAuthRepository implements AuthenticationRepository {
  private final SessionApi sessionApi;
  private final PersonalAccessTokenApi personalAccessTokenApi;
  private final McpSessionApi mcpSessionApi;

  @Inject
  public DatabaseAuthRepository(SessionApi sessionApi, PersonalAccessTokenApi personalAccessTokenApi,
                                McpSessionApi mcpSessionApi) {
    this.sessionApi = sessionApi;
    this.personalAccessTokenApi = personalAccessTokenApi;
    this.mcpSessionApi = mcpSessionApi;
  }

  @Override
  public @NotNull McpSessionCheck checkMcpSession(@NotNull String token, @Nullable String ipAddress) {
    return mcpSessionApi.check(token, ipAddress);
  }

  @Override
  public @NotNull McpSessionCheck checkMcpSession(@NotNull String token, @Nullable String ipAddress,
                                                 @Nullable UUID organisationId) {
    return mcpSessionApi.check(token, ipAddress, organisationId);
  }

  @Override
  public SessionToken get(String sessionToken) {
    final DBLoginSession session = sessionApi.findSession(sessionToken);

    if (session != null) {
      return new SessionToken.Builder()
          .lastSeen(session.getLastSeen())
          .person(session.getPerson())
          .sessionToken(sessionToken)
          .build();
    }

    return null;
  }

  @Override
  public @Nullable SessionToken getPersonalAccessToken(@NotNull String token, @Nullable String ipAddress) {
    final ActivePersonalAccessToken pat = personalAccessTokenApi.findActive(token, ipAddress);

    return pat == null ? null : fromPersonalAccessToken(pat, token);
  }

  @Override
  public @Nullable SessionToken getLegacyPersonalAccessToken(@NotNull String token, @Nullable String ipAddress) {
    final ActivePersonalAccessToken pat = personalAccessTokenApi.findActiveLegacy(token, ipAddress);

    return pat == null ? null : fromPersonalAccessToken(pat, token);
  }

  /**
   * The session for an active personal access token. Shared so another repository can apply its own checks first.
   */
  public static @NotNull SessionToken fromPersonalAccessToken(@NotNull ActivePersonalAccessToken pat, @NotNull String token) {
    return new SessionToken.Builder()
      .person(pat.getPerson())
      .sessionToken(token)
      .kind(AccessTokenKind.PERSONAL)
      .scopes(pat.getScopes())
      .tokenId(pat.getId())
      .tokenName(pat.getName())
      .expiresAt(pat.getWhenExpires())
      .organisationId(pat.getOrganisationId())
      .ownerInAnyGroup(pat.getOwnerInAnyGroup())
      .build();
  }

  @Override
  public String put(Person person) {
    String token = RandomStringUtils.randomAlphanumeric(36);

    sessionApi.createSession(new DBLoginSession(person, token, Instant.now()));

    return token;
  }

  @Override
  public void invalidate(SecurityContext context) {
    AuthHolder holder = ((AuthHolder)context.getUserPrincipal());

    sessionApi.invalidateSession(holder.getSessionToken().sessionToken);
  }
}
