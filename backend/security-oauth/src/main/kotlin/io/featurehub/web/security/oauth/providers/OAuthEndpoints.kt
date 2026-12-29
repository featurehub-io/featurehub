package io.featurehub.web.security.oauth.providers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.utils.FallbackPropertyConfig
import io.featurehub.web.security.oauth.OAuth2ConfigCheck
import io.featurehub.web.security.oauth.OAuth2LoginException
import io.featurehub.web.security.oauth.SettingUrl
import io.featurehub.web.security.oauth.SsoFailureReason
import jakarta.ws.rs.client.Client
import jakarta.ws.rs.client.ClientBuilder
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** what an authorisation server's metadata says FeatureHub needs to know */
data class DiscoveredEndpoints(
  val issuer: String,
  val authorizationEndpoint: String,
  val tokenEndpoint: String,
  /** from token_endpoint_auth_methods_supported: true for client_secret_basic only, null when it doesn't say */
  val secretInHeader: Boolean?,
  val scopesSupported: List<String>?,
  /** where the metadata came from, for log messages */
  val source: String,
)

/** an HTTP answer: its status and body */
data class MetadataAnswer(val status: Int, val body: String?)

/**
 * A provider's endpoints, from its settings or from its authorisation server's metadata (RFC 8414, or OpenID Connect
 * Discovery).
 *
 * The metadata is fetched when the server starts. Metadata that is wrong (not JSON, for another issuer, without the
 * endpoints, or without the authorization code flow) stops the server, naming what is wrong. A server that can't be
 * reached, or answers with a 5xx (or a 408 or 429), doesn't: the next place the metadata may be is tried, and if none
 * has it, it is fetched again when someone signs in (at most every [retryInterval]), and until then signing in fails
 * as unreachable. A provider with endpoints to use instead ([withoutMetadata]) uses those when the metadata is wrong
 * or can't be fetched, and looks for it again as often, but in the background, so no one's sign-in waits for it.
 */
abstract class OAuthEndpoints(
  /** the provider's name, such as oauth2-generic, for log messages */
  val providerName: String,
  /** where its settings are, such as oauth2.providers.generic */
  val prefix: String,
  private val settings: (String) -> String?,
  private val fetch: (String) -> MetadataAnswer,
  private val clock: Clock,
  /** what fetches the metadata again while there are other endpoints to use */
  private val background: Executor,
) {
  private val log = LoggerFactory.getLogger(OAuthEndpoints::class.java)

  /** the issuer set for it, which its metadata must name exactly */
  val issuer: String? = setting("issuer")
  val metadataUrl: String? = setting("metadata-url")

  /** true when the endpoints in the metadata may be http on another machine */
  protected open val allowInsecure: Boolean = setting(OAuth2ConfigCheck.ALLOW_INSECURE_METADATA) == "true"

  protected open val authUrl: String? = null
  protected open val tokenUrl: String? = null

  /**
   * The issuers to look for metadata for, in order. Their metadata must name the issuer it was fetched for, unless
   * [strictIssuer] is false, when a different one is only warned about.
   */
  protected abstract fun issuers(): List<String>

  protected open val strictIssuer: Boolean = true

  /** whether to look where RFC 8414 puts the metadata, at the root of the issuer's host, as well as under the issuer */
  protected open val rootMetadata: Boolean = true

  /** what is wrong with an endpoint in metadata for [issuer], beyond not being a URL or being http, or null */
  protected open fun endpointProblem(endpoint: String, issuer: String): String? = null

  /** the endpoints to use while the metadata is wrong or isn't there, instead of stopping the server, if there are any */
  protected open fun withoutMetadata(): DiscoveredEndpoints? = null

  /** what to tell someone whose provider's metadata can't be found */
  protected abstract val notFoundHint: String

  /** true when the endpoints come (or are to come) from the authorisation server's metadata */
  open val discovers: Boolean
    get() = issuer != null || metadataUrl != null

  @Volatile
  private var discovered: DiscoveredEndpoints? = null

  @Volatile
  private var lastAttempt: Instant? = null

  /** in use since the metadata turned out to be wrong, or not there, until it can be used */
  @Volatile
  private var fallback: DiscoveredEndpoints? = null

  /** what was wrong with it, logged again only when that changes */
  private var fallbackProblem: String? = null

  /** true from when a fetch in the background is asked for until it ends, so there is only one */
  private val fetchingInBackground = AtomicBoolean(false)

  /** why the last fetch failed: unreachable, or (only after the server started) wrong metadata */
  @Volatile
  private var lastFailure: SsoFailureReason = SsoFailureReason.UNREACHABLE

  /** the endpoints, fetching the metadata again if it couldn't be fetched before */
  fun authorizationEndpoint(): String = authUrl ?: endpoints().authorizationEndpoint

  fun tokenEndpoint(): String = tokenUrl ?: endpoints().tokenEndpoint

  /** what the metadata says about sending the secret, or null when there is none, or it doesn't say */
  fun secretInHeader(): Boolean? = discoveredOrRetry()?.secretInHeader

  fun scopesSupported(): List<String>? = discovered?.scopesSupported

  /** fetches the metadata when the server starts: see the class */
  fun load() {
    if (!discovers) return
    tryLoad(startup = true)
  }

  private fun endpoints(): DiscoveredEndpoints = discoveredOrRetry() ?: throw OAuth2LoginException(lastFailure, null,
    "the authorisation server's metadata hasn't been fetched")

  /**
   * What the metadata says, fetching it again if it couldn't be before; null when it still can't, or none is used.
   * With endpoints to use instead, those are returned at once and the metadata is for a later sign-in.
   */
  private fun discoveredOrRetry(): DiscoveredEndpoints? {
    if (!discovers) return null
    discovered?.let { return it }

    fallback?.let { instead ->
      if (retryIsDue()) retryInBackground()
      return instead
    }

    if (retryIsDue()) {
      synchronized(this) {
        // again, as someone else may have fetched it (or failed to) while this waited
        if (discovered == null && retryIsDue()) tryLoad(startup = false)
      }
    }

    return discovered ?: fallback
  }

  private fun retryInBackground() {
    if (!fetchingInBackground.compareAndSet(false, true)) return

    // again, as one that ended since this was last checked may have found it, or failed to
    if (discovered != null || !retryIsDue()) {
      fetchingInBackground.set(false)
      return
    }

    try {
      background.execute {
        try {
          tryLoad(startup = false)
        } catch (e: Exception) {
          log.error("OAuth2 {}: fetching the authorisation server's metadata failed unexpectedly", providerName, e)
        } finally {
          fetchingInBackground.set(false)
        }
      }
    } catch (e: Throwable) {
      // no thread to be had: signing in carries on with the endpoints there are, and a later one asks again
      fetchingInBackground.set(false)
      log.warn("OAuth2 {}: couldn't fetch the authorisation server's metadata again", providerName, e)
    }
  }

  private fun retryIsDue(): Boolean =
    lastAttempt.let { it == null || Duration.between(it, clock.instant()) >= retryInterval }

  private fun tryLoad(startup: Boolean) {
    lastAttempt = clock.instant()
    try {
      val found = discover()
      discovered = found
      log.info("OAuth2 {}: using the authorisation server metadata from {}: authorization endpoint {}, " +
        "token endpoint {}{}", providerName, found.source, SettingUrl.forLog(authUrl ?: found.authorizationEndpoint),
        SettingUrl.forLog(tokenUrl ?: found.tokenEndpoint),
        if (authUrl != null || tokenUrl != null) " (auth-url and token-url, where set, are used instead)" else "")
    } catch (e: IllegalStateException) {
      val instead = withoutMetadata()
      if (instead != null) {
        fallback = instead
        if (fallbackProblem != e.message) {
          fallbackProblem = e.message
          log.warn("{}. Signing in uses {} and {} until it can be used", e.message,
            SettingUrl.forLog(instead.authorizationEndpoint), SettingUrl.forLog(instead.tokenEndpoint))
        }
        return
      }
      // wrong metadata stops the server when it starts; found later (it was unreachable then), it is logged instead
      if (startup) throw e
      lastFailure = SsoFailureReason.CONFIGURATION
      log.error("{}", e.message)
    } catch (e: Unreachable) {
      val instead = withoutMetadata()
      if (instead != null) {
        fallback = instead
        val problem = "OAuth2 $providerName: ${e.message}"
        if (fallbackProblem != problem) {
          fallbackProblem = problem
          log.warn("{}. Signing in uses {} and {} until it can be fetched", problem,
            SettingUrl.forLog(instead.authorizationEndpoint), SettingUrl.forLog(instead.tokenEndpoint))
        }
        return
      }
      lastFailure = SsoFailureReason.UNREACHABLE
      log.error("OAuth2 {}: {}. {}", providerName, e.message,
        if (startup) "FeatureHub starts anyway, and fetches it again when someone signs in; until it can, signing " +
          "in with this provider fails." else "Signing in with this provider fails until it can be fetched.")
    } finally {
      // a slow fetch can take longer than the interval, which is counted from its end
      lastAttempt = clock.instant()
    }
  }

  /** where the metadata may be, in the order they are tried */
  fun candidates(): List<String> = locations().map { it.first }

  /** each place the metadata may be, with the issuer it must name there (null: whichever it names) */
  private fun locations(): List<Pair<String, String?>> {
    metadataUrl?.let { return listOf(it to issuer) }
    return issuers().flatMap { issuer ->
      val i = issuer.trimEnd('/')
      val uri = URI.create(i)
      val origin = "${uri.scheme}://${uri.rawAuthority}"
      val path = uri.rawPath ?: ""
      // RFC 8414 puts the well-known part between the host and the issuer's path; OpenID Connect Discovery appends it
      listOfNotNull(if (rootMetadata) "$origin/.well-known/oauth-authorization-server$path" to issuer else null,
        "$i/.well-known/openid-configuration" to issuer)
    }.distinctBy { it.first }
  }

  private fun discover(): DiscoveredEndpoints {
    val tried = mutableListOf<String>()
    // a place that can't be reached may be another application on the same host: the next is tried, and only if none
    // has the metadata is it unreachable
    val unreachable = mutableListOf<String>()

    for ((candidate, expectedIssuer) in locations()) {
      val url = SettingUrl.forLog(candidate)
      val answer = try {
        fetch(candidate)
      } catch (e: Exception) {
        val root = generateSequence(e as Throwable) { it.cause }.last()
        unreachable.add("couldn't fetch the authorisation server's metadata from $url " +
          "(${root.javaClass.simpleName}: ${root.message?.replace(candidate, url)})")
        continue
      }

      // 408 (timed out) and 429 (asked too often) say as little about where the metadata is as a 5xx does
      if (answer.status >= 500 || answer.status == 408 || answer.status == 429) {
        unreachable.add("fetching the authorisation server's metadata from $url answered HTTP ${answer.status}")
        continue
      }

      // a provider with no metadata here can answer anything: AWS Cognito a 400, a gateway a 401 or 403, a web site its
      // own page. So the next place is tried whatever this one says, short of being metadata
      if (answer.status !in 200..299) {
        tried.add("$url (HTTP ${answer.status})")
        continue
      }

      val json = jsonObject(answer.body)
      if (json == null) {
        tried.add("$url (HTTP ${answer.status}, but not a JSON object)")
        continue
      }

      return parse(url, json, expectedIssuer)
    }

    if (unreachable.isNotEmpty()) {
      throw Unreachable((unreachable + tried.map { "there is none at $it" }).joinToString("; "))
    }
    throw misconfigured("there is no authorisation server metadata at ${tried.joinToString(" or ")}. $notFoundHint")
  }

  private fun jsonObject(body: String?): JsonNode? = try {
    mapper.readTree(body ?: "")?.takeIf { it.isObject }
  } catch (e: Exception) {
    null
  }

  private fun parse(url: String, json: JsonNode, expectedIssuer: String?): DiscoveredEndpoints {
    fun text(name: String) = json.get(name)?.takeIf { it.isTextual }?.asText()?.takeIf { it.isNotBlank() }
    fun list(name: String) = json.get(name)?.takeIf { it.isArray }?.mapNotNull { n -> n.takeIf { it.isTextual }?.asText() }

    val foundIssuer = text("issuer") ?: throw misconfigured("the authorisation server metadata at $url has no issuer")

    // RFC 8414 3.3 and OpenID Connect Discovery 4.3: the metadata must be for the issuer it was asked about. They want
    // it to be exactly the same; a trailing / is let differ on purpose, as it is easily left off the setting
    if (expectedIssuer != null && foundIssuer.trimEnd('/') != expectedIssuer.trimEnd('/')) {
      if (strictIssuer) {
        throw misconfigured("the authorisation server metadata at $url is for issuer `$foundIssuer`, not " +
          "$prefix.issuer `$expectedIssuer`: set the issuer exactly as the provider gives it")
      }
      log.warn("OAuth2 {}: the authorisation server metadata at {} is for issuer `{}`, not `{}`: the provider is " +
        "probably set up with another public URL than the one FeatureHub reaches it at. Set {}.issuer to `{}` to " +
        "check it exactly", providerName, url, foundIssuer, expectedIssuer, prefix, foundIssuer)
    }

    val authorization = text("authorization_endpoint")
    val token = text("token_endpoint")
    if ((authorization == null && authUrl == null) || (token == null && tokenUrl == null)) {
      throw misconfigured("the authorisation server metadata at $url has no " +
        listOfNotNull(if (authorization == null) "authorization_endpoint" else null,
          if (token == null) "token_endpoint" else null).joinToString(" or "))
    }

    if (authUrl == null) checkEndpoint(url, foundIssuer, "authorization_endpoint", authorization!!)
    if (tokenUrl == null) checkEndpoint(url, foundIssuer, "token_endpoint", token!!)

    list("response_types_supported")?.let { types ->
      if (types.none { it.split(' ').contains("code") }) {
        throw misconfigured("the authorisation server at $url doesn't support the authorization code flow " +
          "(response_types_supported is $types), which FeatureHub signs in with")
      }
    }

    list("grant_types_supported")?.let { grants ->
      if (!grants.contains("authorization_code")) {
        throw misconfigured("the authorisation server at $url doesn't allow the authorization_code grant " +
          "(grant_types_supported is $grants), which FeatureHub signs in with")
      }
    }

    // FeatureHub sends the secret in the form unless the server only takes it in the Authorization header. Metadata
    // without the list means client_secret_basic to RFC 8414 and OpenID Connect Discovery, but this keeps to the form
    // there, as most providers take it and it is what FeatureHub always did: the docs say to set secret-in-header for
    // a provider that only takes the header and doesn't say so
    val methods = list("token_endpoint_auth_methods_supported")
    val secretInHeader = methods?.let {
      if (it.contains("client_secret_post")) false else if (it.contains("client_secret_basic")) true else null
    }

    return DiscoveredEndpoints(foundIssuer, authorization ?: authUrl!!, token ?: tokenUrl!!, secretInHeader,
      list("scopes_supported"), url)
  }

  /** the client secret goes to one of these, and whoever answers there says who is signing in */
  private fun checkEndpoint(source: String, issuer: String, name: String, endpoint: String) {
    SettingUrl.problem(name, endpoint)?.let {
      throw misconfigured("in the authorisation server metadata at $source, $it")
    }
    if (!allowInsecure && SettingUrl.insecure(endpoint)) {
      throw misconfigured("in the authorisation server metadata at $source, $name is http " +
        "(`${SettingUrl.forLog(endpoint)}`): the provider must use https, or set " +
        "$prefix.${OAuth2ConfigCheck.ALLOW_INSECURE_METADATA}=true if you trust the network in between")
    }
    endpointProblem(endpoint, issuer)?.let {
      throw misconfigured("in the authorisation server metadata at $source, $name `${SettingUrl.forLog(endpoint)}` $it")
    }
  }

  protected fun setting(name: String): String? =
    settings("$prefix.$name")?.trim()?.takeIf { it.isNotEmpty() }

  private fun misconfigured(message: String) =
    IllegalStateException("OAuth2 $providerName is misconfigured: $message")

  private class Unreachable(message: String) : RuntimeException(message)

  companion object {
    private val mapper = ObjectMapper()

    /** more than any provider's metadata: something longer is another kind of page */
    private const val MAXIMUM_METADATA_BYTES = 1024 * 1024

    /** how long after a failed fetch the metadata is fetched again */
    val retryInterval: Duration = Duration.ofSeconds(30)

    /** a thread for each fetch, as there is at most one every [retryInterval], and none once the metadata is found */
    @JvmStatic
    fun ownThread() = Executor { Thread(it, "oauth2-metadata").apply { isDaemon = true }.start() }

    /** a fetch over a client of its own with short timeouts */
    @JvmStatic
    fun httpFetch(): (String) -> MetadataAnswer {
      val client: Client = ClientBuilder.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

      return { url ->
        client.target(url).request("application/json").get().use { response ->
          // an answer that breaks off while it is read is the provider being unreachable
          val body = response.readEntity(InputStream::class.java).use { it.readNBytes(MAXIMUM_METADATA_BYTES + 1) }
          MetadataAnswer(response.status,
            if (body.size > MAXIMUM_METADATA_BYTES) null else String(body, StandardCharsets.UTF_8))
        }
      }
    }

    @JvmStatic
    fun serverSettings(): (String) -> String? = { FallbackPropertyConfig.getConfig(it) }
  }
}

/**
 * The generic provider's endpoints: its auth-url and token-url, or what its metadata says when
 * `oauth2.providers.generic.issuer` or `metadata-url` is set (auth-url and token-url still win when they are set).
 */
class GenericOAuthEndpoints @JvmOverloads constructor(
  settings: (String) -> String?,
  fetch: (String) -> MetadataAnswer,
  clock: Clock = Clock.systemUTC(),
  background: Executor = ownThread(),
) : OAuthEndpoints(GenericOAuthProvider.PROVIDER_NAME, "oauth2.providers.generic", settings, fetch, clock, background) {
  override val authUrl: String? = setting("auth-url")
  override val tokenUrl: String? = setting("token-url")

  override fun issuers(): List<String> = listOfNotNull(issuer)

  override val notFoundHint = "Check oauth2.providers.generic.issuer is the provider's issuer, or set " +
    "oauth2.providers.generic.metadata-url to where its metadata is"

  companion object {
    /** the endpoints from the server's own settings */
    @JvmStatic
    fun fromSettings() = GenericOAuthEndpoints(serverSettings(), httpFetch())
  }
}

/**
 * Keycloak's endpoints, from its realm's metadata: at `oauth2.providers.keycloak.issuer` when it is set,
 * otherwise at `<url>/realms/<realm>` (Keycloak 17 and later) or, failing that, `<url>/auth/realms/<realm>` (earlier
 * versions, and later ones serving under /auth). Only an issuer that is set must be the one the metadata names: one
 * worked out from the url can differ when Keycloak has another public hostname, which is only warned about. Then the
 * endpoints must be at the url or at the issuer the metadata names.
 *
 * With no issuer set, metadata that can't be used doesn't stop the server: FeatureHub signs in at the URLs under
 * `<url>/auth/realms/<realm>` it used before it read the metadata, which a proxy may be all that lets through.
 */
class KeycloakOAuthEndpoints @JvmOverloads constructor(
  settings: (String) -> String?,
  fetch: (String) -> MetadataAnswer,
  clock: Clock = Clock.systemUTC(),
  background: Executor = ownThread(),
) : OAuthEndpoints(KeycloakProvider.PROVIDER_NAME, "oauth2.providers.keycloak", settings, fetch, clock, background) {
  private val url = setting("url")?.trimEnd('/')

  /** as it goes in a URL: its name can have a character a URL can't, such as a space */
  private val realm = setting("realm")?.let { encodeForPath(it) }

  override val discovers: Boolean = true

  override val strictIssuer: Boolean = issuer != null

  /** Keycloak serves a realm's metadata only under the realm, so the root of a host it may share isn't asked */
  override val rootMetadata: Boolean = false

  /** a url that is already http gives nothing away by its endpoints being http too */
  override val allowInsecure: Boolean = super.allowInsecure || (issuer == null && url != null && SettingUrl.insecure(url))

  override fun endpointProblem(endpoint: String, issuer: String): String? {
    if (strictIssuer || origin(endpoint) in listOfNotNull(url, issuer).map { origin(it) }) return null
    return "is neither at $prefix.url nor at the issuer it names (`${SettingUrl.forLog(issuer)}`): set $prefix.issuer " +
      "if that is right"
  }

  override fun withoutMetadata(): DiscoveredEndpoints? {
    // metadata that was asked for exactly must be used: wrong, it stops the server
    if (issuer != null || metadataUrl != null || url == null || realm == null) return null
    val base = "$url/auth/realms/$realm"
    return DiscoveredEndpoints(base, "$base/protocol/openid-connect/auth", "$base/protocol/openid-connect/token", null,
      null, "$prefix.url")
  }

  /**
   * [name] with only what a URL's path can't hold encoded. The rest stays as it is set, a %20 included, as someone may
   * have encoded the name themselves when it went into the URLs unchanged.
   */
  private fun encodeForPath(name: String): String = notInPath.replace(name) {
    it.value.toByteArray(StandardCharsets.UTF_8).joinToString("") { b -> "%%%02X".format(b) }
  }

  /** the scheme, host and port of a URL, with the scheme's own port left out; null when it isn't one */
  private fun origin(url: String): String? = try {
    val uri = URI(url)
    val scheme = uri.scheme.lowercase()
    val host = uri.rawAuthority.substringAfterLast('@').lowercase()
    "$scheme://" + host.removeSuffix(if (scheme == "https") ":443" else ":80")
  } catch (e: Exception) {
    null
  }

  override fun issuers(): List<String> = issuer?.let { listOf(it) } ?: listOf("$url/realms/$realm", "$url/auth/realms/$realm")

  override val notFoundHint = "Check oauth2.providers.keycloak.url is Keycloak's URL and oauth2.providers.keycloak.realm " +
    "is the realm's name (in the same case), or set oauth2.providers.keycloak.issuer to the realm's issuer"

  companion object {
    /** a % that isn't an escape, or anything RFC 3986 doesn't allow in a path */
    private val notInPath = Regex("%(?![0-9A-Fa-f]{2})|[^%A-Za-z0-9\\-._~!$&'()*+,;=:@/]+")

    /** the endpoints from the server's own settings */
    @JvmStatic
    fun fromSettings() = KeycloakOAuthEndpoints(serverSettings(), httpFetch())
  }
}
