package io.featurehub.mr.auth;

import io.featurehub.mr.model.Person;
import jakarta.ws.rs.core.SecurityContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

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
}
