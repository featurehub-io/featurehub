package io.featurehub.mr.auth;

import io.featurehub.db.api.McpSessionCheck;
import io.featurehub.mr.model.Person;
import jakarta.ws.rs.core.SecurityContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public interface AuthenticationRepository {
  SessionToken get(String sessionToken);
  String put(Person person);
  void invalidate(SecurityContext securityContext);

  /**
   * The active personal access token with this value, or null. The value has already passed the format check.
   * Returns null unless overridden, so a deployment that hasn't wired personal access tokens in accepts none.
   */
  default @Nullable SessionToken getPersonalAccessToken(@NotNull String token, @Nullable String ipAddress) {
    return null;
  }

  /**
   * The active legacy personal access token with this value, or null: an admin service account's token from before
   * they were personal access tokens, which has no prefix. Returns null unless overridden, so a deployment that hasn't
   * moved such tokens accepts none this way.
   */
  default @Nullable SessionToken getLegacyPersonalAccessToken(@NotNull String token, @Nullable String ipAddress) {
    return null;
  }

  /**
   * The MCP session holding this access token, checked against its organisation's settings and its person. The value
   * has already passed the format check. Unknown unless overridden, so a deployment that hasn't wired MCP in accepts
   * no MCP token.
   */
  default @NotNull McpSessionCheck checkMcpSession(@NotNull String token, @Nullable String ipAddress) {
    return McpSessionCheck.Unknown.INSTANCE;
  }

  /**
   * As checkMcpSession, for a request that only accepts a session of organisationId (any, when it is null): another
   * organisation's session should be unknown, and its use not recorded. Unless overridden, the organisation is checked
   * by the caller once the session is found.
   */
  default @NotNull McpSessionCheck checkMcpSession(@NotNull String token, @Nullable String ipAddress,
                                                  @Nullable UUID organisationId) {
    return checkMcpSession(token, ipAddress);
  }
}
