package io.featurehub.web.security.saml

import cd.connect.jersey.common.ClientLoggingConfiguration
import com.onelogin.saml2.settings.Saml2Settings
import io.featurehub.jersey.config.CommonConfiguration
import io.featurehub.utils.FallbackPropertyConfig
import io.featurehub.web.security.oauth.NoLoginContinuation
import io.featurehub.web.security.oauth.SsoLoginContinuation
import io.featurehub.web.security.oauth.AuthProviderInfo
import io.featurehub.web.security.oauth.SSOProviderCollection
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
import java.net.URI
import java.security.PrivateKey
import java.security.cert.X509Certificate

class SamlEnvironmentalFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    if (!samlProvidersExist()) return false

    // the providers' own settings are checked as they are loaded, when the server starts (EnvironmentSamlSources)
    SamlMisconfigured.checkFailurePages()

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

        bind(EnvironmentSamlSourceProviderImpl::class.java)
          .to(EnvironmentSamlSourceProvider::class.java)
          .`in`(Singleton::class.java)

        bind(EnvironmentSamlSources::class.java)
          .to(SamlConfigSources::class.java)
          .to(SSOProviderCollection::class.java)
          .`in`(Immediate::class.java)
      }
    })

    return true
  }


  companion object {
    fun samlProvidersExist(): Boolean {
      return FallbackPropertyConfig.getConfig("saml.idp-providers") != null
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

class EnvironmentSamlSources @Inject constructor(
  provider: EnvironmentSamlSourceProvider,
  private val requestStore: SamlRequestStore
) : SamlConfigSources, SSOProviderCollection {
  private val log: Logger = LoggerFactory.getLogger(EnvironmentSamlSources::class.java)
  private val idpProviders: Map<String, SamlServiceProviderConfig>
  private val idpProvidersAsAuthProviders: List<AuthProviderInfo>

  init {
    val client = ClientBuilder.newClient()
      .register(CommonConfiguration::class.java)
      .register(ClientLoggingConfiguration::class.java)

    val problems = mutableListOf<String>()
    idpProviders =
      FallbackPropertyConfig.getConfig("saml.idp-providers", "")
          .split(",")
          .map { it.trim() }
          .filter { it.isNotBlank() }
          .mapNotNull { name ->
            try {
              name to provider.create(name, client)
            } catch (e: SamlMisconfigured) {
              problems.add(e.message!!)
              null
            } catch (e: Exception) {
              problems.add("SAML provider $name can't be loaded: ${e.message}")
              log.error("SAML provider {} can't be loaded", name, e)
              null
            }
          }.toMap()

    if (problems.isNotEmpty()) {
      problems.forEach { log.error("SAML is misconfigured: {}", it) }
      throw IllegalStateException("SAML is misconfigured, so FeatureHub can't start: " + problems.joinToString("; "))
    }

    idpProvidersAsAuthProviders = idpProviders.values.map { SamlConfigAsAuthProvider(it) }

    if (idpProviders.isEmpty()) {
      log.info("SAML config: there are no SAML providers configured.")
    } else {
      log.info("SAML sources: {}", idpProviders.keys)
    }
  }

  override fun getSourceFromRegistrationId(registrationId: String): SamlServiceProviderConfig? {
    return idpProviders[registrationId]
  }

  override val providers: Collection<AuthProviderInfo>
    get() = idpProvidersAsAuthProviders

  override fun requestRedirectUrl(provider: String): String? {
    val found = idpProviders[provider] ?: return null
    val request = SamlRequestGenerator(found).createRequest()
    // so the IdP's answer is accepted only once, and only for this request
    requestStore.recordSent(request, provider)
    return request.url
  }

  /** our own /saml/{id}/auth, next to the assertion consumer (/saml/{id}/sso), which records the request first */
  override fun continuingLoginUrl(provider: String, waiting: String): String? {
    val found = idpProviders[provider] ?: return null
    val acs = found.saml2Settings().spAssertionConsumerServiceUrl.toExternalForm()
    if (!acs.endsWith("/sso")) return null
    return acs.removeSuffix("sso") + "auth?" + SsoLoginContinuation.WAITING_PARAMETER + "=" +
      java.net.URLEncoder.encode(waiting, Charsets.UTF_8)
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

  init {
    _entityIdUri = mandatory("idp.entity-id")
    _spBaseUrl = SamlMisconfigured.urlProblem("saml.${samlProvider}.sp.base-url", mandatory("sp.base-url"))
      ?.let { throw SamlMisconfigured(it) } ?: mandatory("sp.base-url").trimEnd('/')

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
    SamlMisconfigured.urlProblem(key, _entityIdUri)?.let {
      throw SamlMisconfigured("$it, to fetch the identity provider's metadata from (or set " +
        "saml.${samlProvider}.idp.metadata-file or idp.metadata-text)")
    }

    val response = try {
      client.target(_entityIdUri).request().get()
    } catch (e: ProcessingException) {
      val root = generateSequence(e as Throwable) { it.cause }.last()
      throw SamlMisconfigured("SAML provider $samlProvider: couldn't fetch the identity provider's metadata from $key " +
        "`$_entityIdUri` (${root.javaClass.simpleName}: ${root.message}). Check this server can reach it, or set " +
        "saml.${samlProvider}.idp.metadata-file or idp.metadata-text instead")
    }

    if (response.status !in 200..299) {
      throw SamlMisconfigured("SAML provider $samlProvider: fetching the identity provider's metadata from $key " +
        "`$_entityIdUri` answered HTTP ${response.status}. Check the URL, or set saml.${samlProvider}.idp.metadata-file " +
        "or idp.metadata-text instead")
    }

    return response.readEntity(String::class.java)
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
class SamlMisconfigured(message: String) : RuntimeException(message) {
  companion object {
    private val log: Logger = LoggerFactory.getLogger(SamlMisconfigured::class.java)

    /** what is wrong with a setting that must be a full http or https URL, or null when nothing is */
    @JvmStatic
    fun urlProblem(key: String, value: String?): String? {
      if (value.isNullOrBlank()) return "$key must be set"
      val uri = try {
        URI.create(value.trim())
      } catch (e: IllegalArgumentException) {
        return "$key is `$value`, which isn't a URL: ${e.message}"
      }
      if ((uri.scheme != "http" && uri.scheme != "https") || uri.host.isNullOrEmpty()) {
        return "$key is `$value`, which must be a full http:// or https:// URL, with a host"
      }
      return null
    }

    /** the pages a SAML sign-in ends on, which every SAML provider set in the server's config needs */
    @JvmStatic
    fun checkFailurePages(config: (String) -> String? = { FallbackPropertyConfig.getConfig(it) }) {
      val problems = listOf("saml.adminUiUrlSuccess", "saml.adminUiUrlFailure").mapNotNull { urlProblem(it, config(it)) }
      if (problems.isNotEmpty()) {
        problems.forEach { log.error("SAML is misconfigured: {}", it) }
        throw IllegalStateException("SAML is misconfigured, so FeatureHub can't start: " + problems.joinToString("; "))
      }
    }
  }
}
