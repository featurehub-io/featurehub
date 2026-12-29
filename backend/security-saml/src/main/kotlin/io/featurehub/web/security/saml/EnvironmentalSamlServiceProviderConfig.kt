package io.featurehub.web.security.saml

import cd.connect.jersey.common.ClientLoggingConfiguration
import com.onelogin.saml2.settings.Saml2Settings
import io.featurehub.jersey.config.CommonConfiguration
import io.featurehub.utils.FallbackPropertyConfig
import io.featurehub.web.security.oauth.NoLoginContinuation
import io.featurehub.web.security.oauth.SsoLoginContinuation
import io.featurehub.web.security.oauth.AuthProviderInfo
import io.featurehub.web.security.oauth.SSOProviderCollection
import io.featurehub.web.security.oauth.SettingUrl
import io.featurehub.web.security.oauth.providers.SSOProviderCustomisation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import jakarta.ws.rs.client.Client
import jakarta.ws.rs.client.ClientBuilder
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.hk2.api.Immediate
import org.glassfish.jersey.internal.inject.AbstractBinder
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import jakarta.ws.rs.ProcessingException
import java.io.File
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SamlEnvironmentalFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    if (!samlProvidersExist()) return false

    SamlMisconfigured.checkFailurePages()

    // loaded here, not by an injected class: an exception from this stops the server, and one from a class HK2 makes
    // (in the Immediate scope, on a thread of its own) doesn't
    val providers = EnvironmentSamlProviders(EnvironmentSamlSourceProviderImpl()).also { it.retryUnreachable() }

    context.register(SamlResource::class.java)
    context.register(object: AbstractBinder() {
      override fun configure() {
        bind(SamlResponseProviderImpl::class.java)
          .to(SamlImplementationProvider::class.java)
          .`in`(Singleton::class.java)

        // for a single server only: a server that keeps them in a database binds its own with a higher rank
        bind(InMemorySamlRequestStore::class.java)
          .to(SamlRequestStore::class.java)
          .`in`(Singleton::class.java)
          .ranked(0)

        // nothing waits on a login unless the server binds its own (ranked higher)
        bind(NoLoginContinuation::class.java)
          .to(SsoLoginContinuation::class.java)
          .`in`(Singleton::class.java)
          .ranked(0)

        bind(providers).to(EnvironmentSamlProviders::class.java)

        bind(EnvironmentSamlSources::class.java)
          .to(SamlConfigSources::class.java)
          .to(SSOProviderCollection::class.java)
          .`in`(Immediate::class.java)
      }
    })

    return true
  }


  companion object {
    /** whether any provider is listed: a blank list (as a deployment template may leave it) has none */
    fun samlProvidersExist(): Boolean {
      return FallbackPropertyConfig.getConfig("saml.idp-providers", "").split(",").any { it.isNotBlank() }
    }
  }
}

class SamlConfigAsAuthProvider(private val config: SamlServiceProviderConfig) : AuthProviderInfo {
  override val code: String
    get() = config.samlProviderName

  override val exposeOnLoginPage: Boolean
    get() = (config.icon != null && config.buttonBackgroundColor != null && config.buttonText != null)

  override val icon: SSOProviderCustomisation?
    get() = if (config.icon != null && config.buttonBackgroundColor != null && config.buttonText != null)
        SSOProviderCustomisation(config.icon!!, config.buttonBackgroundColor!!, config.buttonText!!) else null
}

//  these two are primarily for testability
interface EnvironmentSamlSourceProvider {
  fun create(code: String, client: Client): SamlServiceProviderConfig
}

class EnvironmentSamlSourceProviderImpl : EnvironmentSamlSourceProvider {
  override fun create(code: String, client: Client): SamlServiceProviderConfig {
    return EnvironmentalSamlServiceProviderConfig(code, client)
  }

}

/**
 * The SAML providers in the server's config, loaded when it is created. One that is misconfigured stops the server
 * (this throws, naming every problem). One whose metadata can't be fetched, as its identity provider can't be reached
 * or answers with a server error, doesn't: people may still sign in another way, so it is left out until it can be
 * ([retryUnreachable]).
 */
class EnvironmentSamlProviders(private val provider: EnvironmentSamlSourceProvider) {
  private val log: Logger = LoggerFactory.getLogger(EnvironmentSamlProviders::class.java)
  private val client: Client = ClientBuilder.newBuilder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .build()
    .register(CommonConfiguration::class.java)
    .register(ClientLoggingConfiguration::class.java)

  private val names: List<String> = FallbackPropertyConfig.getConfig("saml.idp-providers", "")
    .split(",").map { it.trim() }.filter { it.isNotBlank() }.distinct()
  private val loaded = ConcurrentHashMap<String, SamlServiceProviderConfig>()

  /** the providers that couldn't be reached, with why: logged again only when that changes */
  private val unreachable = ConcurrentHashMap<String, String>()

  init {
    val problems = mutableListOf<String>()

    names.forEach { name ->
      try {
        loaded[name] = provider.create(name, client)
      } catch (e: SamlMetadataUnreachable) {
        unreachable[name] = e.message!!
        log.error("{}. FeatureHub starts anyway, and tries again every {} seconds: until it can fetch the metadata, " +
          "nobody can sign in with this provider.", e.message, retryInterval.seconds)
      } catch (e: SamlMisconfigured) {
        problems.add(e.message!!)
      } catch (e: Exception) {
        problems.add("SAML provider $name can't be loaded: ${e.message}")
        log.error("SAML provider {} can't be loaded", name, e)
      }
    }

    if (problems.isNotEmpty()) {
      problems.forEach { log.error("SAML is misconfigured: {}", it) }
      throw IllegalStateException("SAML is misconfigured, so FeatureHub can't start: " + problems.joinToString("; "))
    }

    if (names.isEmpty()) {
      log.info("SAML config: there are no SAML providers configured.")
    } else {
      log.info("SAML sources: {}", all().map { it.samlProviderName })
    }
  }

  operator fun get(name: String): SamlServiceProviderConfig? = loaded[name]

  /** the ones that are loaded, in the order they are configured */
  fun all(): List<SamlServiceProviderConfig> = names.mapNotNull { loaded[it] }

  fun isUnreachable(name: String): Boolean = unreachable.containsKey(name)

  /** tries the providers that couldn't be reached again, in the background, until each of them is loaded */
  fun retryUnreachable() {
    if (unreachable.isEmpty()) return

    val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "saml-metadata-retry").apply { isDaemon = true } }
    timer.scheduleWithFixedDelay({
      loadUnreachable()
      if (unreachable.isEmpty()) timer.shutdown()
    }, retryInterval.seconds, retryInterval.seconds, TimeUnit.SECONDS)
  }

  /** tries each provider that couldn't be reached once more */
  fun loadUnreachable() {
    unreachable.keys.forEach { name ->
      try {
        loaded[name] = provider.create(name, client)
        unreachable.remove(name)
        log.info("SAML provider {}: its metadata has been fetched, so people can sign in with it", name)
      } catch (e: Exception) {
        // the server is running, so metadata that turns out to be wrong is logged, and tried again in case it is fixed
        val problem = e.message ?: e.javaClass.simpleName
        if (unreachable.put(name, problem) != problem) log.error("SAML provider {} still can't be used: {}", name, problem)
      }
    }
  }

  companion object {
    /** how long after metadata couldn't be fetched it is tried again */
    val retryInterval: Duration = Duration.ofSeconds(30)
  }
}

class EnvironmentSamlSources @Inject constructor(
  private val samlProviders: EnvironmentSamlProviders,
) : SamlConfigSources, SSOProviderCollection {
  override fun getSourceFromRegistrationId(registrationId: String): SamlServiceProviderConfig? {
    return samlProviders[registrationId]
  }

  override fun isUnreachable(registrationId: String): Boolean = samlProviders.isUnreachable(registrationId)

  override val providers: Collection<AuthProviderInfo>
    get() = samlProviders.all().map { SamlConfigAsAuthProvider(it) }

  /**
   * Our own /saml/{id}/auth, which records the request when the browser actually starts the login: building the
   * provider's URL here would record one for every anonymous look at the login page.
   */
  override fun requestRedirectUrl(provider: String): String? =
    samlProviders[provider]?.let { SamlServiceProviderConfig.authUrl(it) }

  /** our own /saml/{id}/auth, next to the assertion consumer (/saml/{id}/sso), which records the request first */
  override fun continuingLoginUrl(provider: String, waiting: String): String? {
    val found = samlProviders[provider] ?: return null
    return SamlServiceProviderConfig.authUrl(found)?.let { it + "?" + SsoLoginContinuation.WAITING_PARAMETER + "=" +
      java.net.URLEncoder.encode(waiting, Charsets.UTF_8) }
  }
}

class EnvironmentalSamlServiceProviderConfig(private val samlProvider: String, client: Client) : SamlServiceProviderConfig {
  private var _idpMetadataText: String
  private val _entityIdUri: String
  private val _spBaseUrl: String
  private val _signatureVerifier: SamlCertificateConverter
  private val _saml2Settings: FeatureHubSaml2Settings
  private val _iconUrl: String?
  private val _buttonBackgroundColor: String?
  private val _buttonText: String?
  private val _emailDomainMatching: List<String>
  private val _requireUser: Boolean
  private val log: Logger = LoggerFactory.getLogger(EnvironmentalSamlServiceProviderConfig::class.java)

  init {
    _entityIdUri = mandatory("idp.entity-id")
    _spBaseUrl = SettingUrl.problem("saml.${samlProvider}.sp.base-url", mandatory("sp.base-url"))
      ?.let { throw SamlMisconfigured(it) } ?: mandatory("sp.base-url")

    if (_spBaseUrl.endsWith("/")) {
      // not trimmed: the identity provider may know FeatureHub by these URLs, and would refuse any others
      log.warn("SAML provider {}: saml.{}.sp.base-url ends in /, so its assertion consumer (ACS) URL and SP entity ID " +
        "have a doubled slash (//saml/). They only work behind a proxy that makes it one. Take the / off the setting, " +
        "and change both URLs at the identity provider to match.", samlProvider, samlProvider)
    }

     _requireUser = FallbackPropertyConfig.getConfig("auth.userMustBeCreatedFirst", "false") == "true"

    _iconUrl = FallbackPropertyConfig.getConfig("saml.${samlProvider}.login.icon-url")
    _buttonBackgroundColor = FallbackPropertyConfig.getConfig("saml.${samlProvider}.login.button-background-color")
    _buttonText = FallbackPropertyConfig.getConfig("saml.${samlProvider}.login.button-text")

    _emailDomainMatching = FallbackPropertyConfig.getConfig("saml.${samlProvider}.email-domains", "")
      .split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { it.lowercase() }

    _signatureVerifier = SamlCertificateConverter.forProvider(samlProvider,
      mandatory("sp.x509-cert"),
      FallbackPropertyConfig.getConfig("saml.${samlProvider}.sp.x509-cert-new")?.takeIf { it.isNotBlank() },
      mandatory("sp.private-key"),
      FallbackPropertyConfig.getConfig("saml.${samlProvider}.sp.private-key-alg", "RSA")
    )

    _idpMetadataText = loadMetadata(client)

    _saml2Settings = try {
      FeatureHubSaml2Settings(this)
    } catch (e: Exception) {
      throw SamlMisconfigured("SAML provider $samlProvider: the identity provider's metadata (${metadataSource()}) " +
        "can't be read as SAML IdP metadata: ${e.message}")
    }

    if (_saml2Settings.idpSingleSignOnServiceUrl == null) {
      throw SamlMisconfigured("SAML provider $samlProvider: the identity provider's metadata (${metadataSource()}) " +
        "has no single sign-on (SingleSignOnService) URL for the HTTP-Redirect binding")
    }
  }

  private fun mandatory(setting: String): String =
    FallbackPropertyConfig.getConfig("saml.${samlProvider}.$setting")?.trim()?.takeIf { it.isNotEmpty() }
      ?: throw SamlMisconfigured("saml.${samlProvider}.$setting must be set, as saml.idp-providers lists $samlProvider")

  private fun metadataSource(): String = when {
    FallbackPropertyConfig.getConfig("saml.${samlProvider}.idp.metadata-file") != null ->
      "saml.${samlProvider}.idp.metadata-file"
    FallbackPropertyConfig.getConfig("saml.${samlProvider}.idp.metadata-text") != null ->
      "saml.${samlProvider}.idp.metadata-text"
    else -> "fetched from saml.${samlProvider}.idp.entity-id"
  }

  /** the IdP's metadata, from the file, the text or the entity id's URL, in that order */
  private fun loadMetadata(client: Client): String {
    val idpMetadataPath = FallbackPropertyConfig.getConfig("saml.${samlProvider}.idp.metadata-file")

    if (idpMetadataPath != null) {
      return try {
        File(idpMetadataPath).readText()
      } catch (e: Exception) {
        throw SamlMisconfigured("saml.${samlProvider}.idp.metadata-file is `$idpMetadataPath`, which can't be read: " +
          "${e.javaClass.simpleName}: ${e.message}")
      }
    }

    // they could load it using a tool into an environment variable for instance - such as Pulumi
    FallbackPropertyConfig.getConfig("saml.${samlProvider}.idp.metadata-text")?.let { return it }

    // ok, its neither of these, so load it from the remote source
    val key = "saml.${samlProvider}.idp.entity-id"
    SettingUrl.problem(key, _entityIdUri)?.let {
      throw SamlMisconfigured("$it, to fetch the identity provider's metadata from (or set " +
        "saml.${samlProvider}.idp.metadata-file or idp.metadata-text)")
    }

    val loggedUrl = SettingUrl.forLog(_entityIdUri)
    val response = try {
      client.target(_entityIdUri).request().get()
    } catch (e: ProcessingException) {
      val root = generateSequence(e as Throwable) { it.cause }.last()
      throw SamlMetadataUnreachable("SAML provider $samlProvider: couldn't fetch the identity provider's metadata from " +
        "$key `$loggedUrl` (${root.javaClass.simpleName}: ${root.message?.replace(_entityIdUri, loggedUrl)}). Check " +
        "this server can reach it, or set saml.${samlProvider}.idp.metadata-file or idp.metadata-text instead")
    }

    // closed whatever it answered, so an error page's body doesn't hold the connection
    return response.use {
      if (response.status !in 200..299) {
        val problem = "SAML provider $samlProvider: fetching the identity provider's metadata from $key " +
          "`$loggedUrl` answered HTTP ${response.status}. Check the URL, or set saml.${samlProvider}.idp.metadata-file " +
          "or idp.metadata-text instead"
        // 408 (timed out) and 429 (asked too often) are worth trying again too
        throw if (response.status >= 500 || response.status == 408 || response.status == 429) SamlMetadataUnreachable(problem) else SamlMisconfigured(problem)
      }

      try {
        response.readEntity(String::class.java)
      } catch (e: ProcessingException) {
        throw SamlMetadataUnreachable("SAML provider $samlProvider: the identity provider's metadata from $key " +
          "`$loggedUrl` broke off while it was read")
      }
    }
  }

  override val userMustExist: Boolean
    get() = _requireUser

  override val samlProviderName: String
    get() = samlProvider

  override val idpEntityId: String
    get() = _entityIdUri
  override val spBaseUrl: String
    get() = _spBaseUrl
  override val idpMetadataText: String
    get() = _idpMetadataText
  override val spX509Cert: X509Certificate
    get() = _signatureVerifier.x509Certificate
  override val spX509CertNew: X509Certificate?
    get() = _signatureVerifier.x509CertificateNew
  override val spPrivateKey: PrivateKey
    get() = _signatureVerifier.privateKey
  override val icon: String?
    get() = _iconUrl
  override val buttonBackgroundColor: String?
    get() = _buttonBackgroundColor
  override val buttonText: String?
    get() = _buttonText
  override val mustMatchEmailDomains: List<String>
    get() = _emailDomainMatching
  override val debug: Boolean
    get() = FallbackPropertyConfig.getConfig("saml.${samlProvider}.debug", "false") == "true"

  override fun saml2Settings(): Saml2Settings {
    return _saml2Settings
  }
}

/** a SAML setting that is missing or wrong, naming it, which stops the server starting */
open class SamlMisconfigured(message: String) : RuntimeException(message) {
  companion object {
    private val log: Logger = LoggerFactory.getLogger(SamlMisconfigured::class.java)

    /** the pages a SAML sign-in ends on, which every SAML provider set in the server's config needs */
    @JvmStatic
    fun checkFailurePages(config: (String) -> String? = { FallbackPropertyConfig.getConfig(it) }) {
      val problems = listOf("saml.adminUiUrlSuccess", "saml.adminUiUrlFailure").mapNotNull {
        SettingUrl.pageProblem(it, config(it))
      }
      if (problems.isNotEmpty()) {
        problems.forEach { log.error("SAML is misconfigured: {}", it) }
        throw IllegalStateException("SAML is misconfigured, so FeatureHub can't start: " + problems.joinToString("; "))
      }
    }
  }
}

/** the identity provider's metadata couldn't be fetched just now, though the settings may well be right */
class SamlMetadataUnreachable(message: String) : SamlMisconfigured(message)
