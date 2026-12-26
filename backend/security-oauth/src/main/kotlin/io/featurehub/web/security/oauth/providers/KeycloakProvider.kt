package io.featurehub.web.security.oauth.providers

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.web.security.oauth.AuthClientResult
import jakarta.inject.Inject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Keycloak, whose endpoints come from its realm's metadata (see [KeycloakOAuthEndpoints]), so it works whether or not
 * Keycloak serves under /auth.
 */
class KeycloakProvider @Inject constructor(private val endpoints: KeycloakOAuthEndpoints) : OAuth2Provider {
  /** the endpoints from its settings, fetching its realm's metadata itself */
  constructor() : this(KeycloakOAuthEndpoints.fromSettings().also { it.load() })

  // blank for a public client, which has no secret
  @ConfigKey("oauth2.providers.keycloak.secret")
  override var clientSecret: String? = ""
    protected set

  @ConfigKey("oauth2.providers.keycloak.id")
  override var clientId: String? = null
    protected set

  @ConfigKey("oauth2.redirectUrl")
  protected var redirectUrl: String? = null

  init {
    DeclaredConfigResolver.resolve(this)
  }

  override fun discoverProviderUser(authed: AuthClientResult): ProviderUser? {
    val idInfo = Jwt.decodeJwt(authed.accessToken) ?: return null
    // a token with no email claim is no one, not a person called "null"
    return ProviderUser(idInfo["email"]?.toString(), idInfo["name"]?.toString())
  }

  override fun providerName(): String {
    return PROVIDER_NAME
  }

  override fun requestTokenUrl(): String {
    return endpoints.tokenEndpoint()
  }

  override fun requestAuthorizationUrl(): String {
    val base = endpoints.authorizationEndpoint()
    return base + (if (base.contains("?")) "&" else "?") + "client_id=" +
      URLEncoder.encode(clientId, StandardCharsets.UTF_8) + "&response_type=code&scope=profile%20email&redirect_uri=" +
      URLEncoder.encode(redirectUrl, StandardCharsets.UTF_8)
  }

  companion object {
    const val PROVIDER_NAME = "oauth2-keycloak"
  }
}
