package io.featurehub.web.security.oauth.providers

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.web.security.oauth.AuthClientResult
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.inject.Inject
import jakarta.ws.rs.client.Invocation
import jakarta.ws.rs.core.Form
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A generic OAuth2 provider. This lets us specify as much as possible about the provider, including the
 * way it will appear on the front end. This may get more detailed over time depending on requirements.
 *
 * Most of the other providers are convenience layers on top of this one, they know what the URL is, etc, but
 * in some cases (e.g. Github) they require some extra tweaking. This one bases itself on the OAuth provider returning
 * a JWT and the email and name being available in that.
 *
 * How to test:
 * Set yourself up for Keycloak according to your documentation. You will also need to serve an icon that is a PNG or JPEG
 * that is 48x48 pixels.
 *
 * If you just want to see the image appearing and make sure it clicks through to some random location, you can do something like:
 *
oauth2.providers.generic.secret=123
oauth2.providers.generic.auth-url=http://localhost:8900
oauth2.providers.generic.id=356
oauth2.providers.generic.scope=profile email
oauth2.providers.generic.token-url=http://localhost:8900/token
oauth2.providers.generic.icon.url=http://localhost:8097/my-icon.jpeg
oauth2.providers.generic.icon.background-color=0xFFF44336
oauth2.providers.generic.icon.text=Sign in with MyCompany
 *
 * Serving an image from your local machine:
 * - download an image to some location on your disk
 * - run nginx in Docker, e.g. : "docker run -p 8097:80 -v $HOME/Downloads:/usr/share/nginx/html nginx" runs docker and points
 * nginx's home directory to your local Downloads folder.
 * - find the docker instance (docker ps), and then exec into it (docker exec -it <id> /bin/bash)
 * - apt-get update && apt-get install vim (or nano, or your editor of choice)
 * - edit the /etc/nginx/conf.d/default.conf file, and where it specifies "location /" make it look like this (you need CORS support):
location / {
  add_header Access-Control-Allow-Origin *;
  root   /usr/share/nginx/html;
  index  index.html index.htm;
}
 * you should now be able to specify your icon as http://localhost:8097/<image-name> in the config.
 */

class GenericOAuthProvider @Inject constructor(private val endpoints: GenericOAuthEndpoints) : OAuth2Provider {
  /** the endpoints from its settings, fetching its authorisation server's metadata itself if it is set to */
  constructor() : this(GenericOAuthEndpoints.fromSettings().also { it.load() })

  private val log: Logger = LoggerFactory.getLogger(GenericOAuthProvider::class.java)
  // blank for a public client, which has no secret
  @ConfigKey("oauth2.providers.generic.secret")
  override var clientSecret: String? = ""
    protected set

  @ConfigKey("oauth2.providers.generic.id")
  override var clientId: String? = null
    protected set

  // when it isn't set, the authorisation server's metadata (if it is used) decides, otherwise false. Read as
  // FallbackPropertyConfig does, as a @ConfigKey with no default must be set.
  var secretInHeader: Boolean? = FallbackPropertyConfig.getConfig("oauth2.providers.generic.secret-in-header")
    ?.trim()?.takeIf { it.isNotEmpty() }?.toBoolean()

  // when it isn't set: "openid profile email" with the authorisation server's metadata, otherwise "profile email"
  var scope: String? = FallbackPropertyConfig.getConfig("oauth2.providers.generic.scope")

  @ConfigKey("oauth2.providers.generic.name-fields")
  var nameFields: List<String> = listOf("name")

  @ConfigKey("oauth2.providers.generic.email-field")
  var email: String? = "email"

  @ConfigKey("oauth2.providers.generic.icon.url")
  var iconUrl: String? = null

  @ConfigKey("oauth2.providers.generic.icon.background-color")
  var iconBackgroundColor: String? = null

  @ConfigKey("oauth2.providers.generic.icon.text")
  var iconText: String? = null

  @ConfigKey("oauth2.redirectUrl")
  protected var redirectUrl: String? = null

  @ConfigKey("oauth2.providers.generic.token-header-pairs")
  protected var tokenExtraHeaders: Map<String, String?>? = mapOf()

  @ConfigKey("oauth2.providers.generic.token-form-pairs")
  protected var tokenFormExtraValues: Map<String, String?>? = mapOf()

  @ConfigKey("oauth2.providers.generic.use-access-token")
  protected var useAccessToken: Boolean? = false

  private val scopesChecked = AtomicBoolean()

  /** the scopes asked for */
  val scopes: String

  init {
    DeclaredConfigResolver.resolve(this)

    // an OpenID Connect provider (which discovery mostly finds) only sends an ID token for the openid scope
    scopes = scope?.trim()?.takeIf { it.isNotEmpty() } ?: if (endpoints.discovers) "openid profile email" else
      "profile email"

    checkScopes()
  }

  /** warns, once there is metadata, about scopes it doesn't list: it may only be fetched after the server started */
  private fun checkScopes() {
    val supported = endpoints.scopesSupported() ?: return
    if (scopesChecked.getAndSet(true)) return

    val missing = scopes.split(' ').filter { it.isNotBlank() && it !in supported }
    if (missing.isNotEmpty()) {
      log.warn("OAuth2 oauth2-generic: the authorisation server's metadata doesn't list the scopes {} that " +
        "FeatureHub asks for (oauth2.providers.generic.scope is `{}`): the provider may refuse them", missing, scopes)
    }
  }

  private fun authorizationUrl(): String {
    val base = endpoints.authorizationEndpoint()
    checkScopes()
    val encodedScope = URLEncoder.encode(scopes, StandardCharsets.UTF_8)
    val encodedClientId = URLEncoder.encode(clientId, StandardCharsets.UTF_8)
    val encodedUrl = URLEncoder.encode(redirectUrl, StandardCharsets.UTF_8)
    val qAuth = if (base.contains("?")) "&" else "?"

    return "$base${qAuth}client_id=${encodedClientId}&response_type=code&scope=${encodedScope}&redirect_uri=${encodedUrl}"
  }

  override fun discoverProviderUser(authed: AuthClientResult): ProviderUser? {
    val jwt = if (useAccessToken == true) authed.accessToken else authed.idToken
    val idInfo = Jwt.decodeJwt(jwt) ?: return null
    if (idInfo[email] == null) {
      // the claim names, not their values: they are the person's details
      log.error("OAuth2 oauth2-generic: the token has no `{}` claim (oauth2.providers.generic.email-field) for the " +
        "email address. Its claims are: {}", email, idInfo.keys.sorted())
      return null
    }

    val name = StringBuilder()

    nameFields.forEach { field ->
      val value = idInfo[field]?.toString()
      if (value != null) {
        name.append("${value} ")
      }
    }

    val realName = name.toString().trim()
    if (realName.isEmpty()) {
      log.error("OAuth2 oauth2-generic: the token has none of the claims {} (oauth2.providers.generic.name-fields) " +
        "for the person's name. Its claims are: {}", nameFields, idInfo.keys.sorted())
      return null
    }

    return ProviderUser(idInfo[email]?.toString(), realName)
  }

  override fun providerName(): String {
    return PROVIDER_NAME
  }

  override fun requestTokenUrl(): String {
    return endpoints.tokenEndpoint()
  }

  override fun requestAuthorizationUrl(): String {
    return authorizationUrl()
  }

  override fun enhanceTokenRequest(request: Invocation.Builder, form: Form) {
    loadExtraHeaders(request, tokenExtraHeaders)
    if (tokenFormExtraValues?.isNotEmpty() == true) {
      tokenFormExtraValues!!.forEach { k, v ->
        if (v != null) {
          form.param(k, v)
        }
      }
    }
  }

  fun loadExtraHeaders(request: Invocation.Builder, headers: Map<String, String?>?) {
    if (headers?.isNotEmpty() == true) {
      headers.forEach { k, v ->
        if (v != null) {
          request.header(k, v)
        }
      }
    }
  }

  override fun providerIcon(): SSOProviderCustomisation {
    return SSOProviderCustomisation(iconUrl!!, iconBackgroundColor!!, iconText!!)
  }

  override fun isSecretInHeader(): Boolean {
    // a public client has no secret to put there
    return secretInHeader ?: (!clientSecret.isNullOrBlank() && endpoints.secretInHeader() == true)
  }

  companion object {
    const val PROVIDER_NAME = "oauth2-generic"
  }
}
