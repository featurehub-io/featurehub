package io.featurehub.web.security.oauth

import io.featurehub.utils.FallbackPropertyConfig
import io.featurehub.web.security.oauth.providers.AzureProvider
import io.featurehub.web.security.oauth.providers.GenericOAuthProvider
import io.featurehub.web.security.oauth.providers.GithubProvider
import io.featurehub.web.security.oauth.providers.GoogleProvider
import io.featurehub.web.security.oauth.providers.KeycloakProvider
import org.slf4j.LoggerFactory
import java.net.URI

/**
 * Checks the OAuth2 settings when the server starts, so a missing or malformed one stops it with a message that names
 * the setting, rather than failing (or doing something odd) the first time someone tries to sign in.
 */
object OAuth2ConfigCheck {
  private val log = LoggerFactory.getLogger(OAuth2ConfigCheck::class.java)

  /**
   * The settings a provider needs, under its prefix, and which of them must be http or https URLs. A provider that
   * [allowsPublicClients] works without a secret, for a client its provider doesn't give one.
   */
  data class ProviderSettings(val name: String, val prefix: String, val required: List<String>,
                              val urls: List<String> = listOf(), val allowsPublicClients: Boolean = false)

  val providers = listOf(
    ProviderSettings(GoogleProvider.PROVIDER_NAME, "oauth2.providers.google", listOf("id", "secret")),
    ProviderSettings(GithubProvider.PROVIDER_NAME, "oauth2.providers.github", listOf("id", "secret")),
    ProviderSettings(AzureProvider.PROVIDER_NAME, "oauth2.providers.azure", listOf("id", "secret", "tenant")),
    ProviderSettings(KeycloakProvider.PROVIDER_NAME, "oauth2.providers.keycloak",
      listOf("id", "url", "realm"), listOf("url", "issuer", "metadata-url"), allowsPublicClients = true),
    ProviderSettings(GenericOAuthProvider.PROVIDER_NAME, "oauth2.providers.generic",
      listOf("id", "auth-url", "token-url", "icon.url", "icon.background-color", "icon.text"),
      listOf("auth-url", "token-url", "issuer", "metadata-url"), allowsPublicClients = true),
  )

  /** settings a provider doesn't need when its issuer (or metadata url) says where its metadata is */
  private val discoveredSettings = listOf("auth-url", "token-url", "url", "realm")

  const val REDIRECT_URL = "oauth2.redirectUrl"
  const val SUCCESS_URL = "oauth2.adminUiUrlSuccess"
  const val FAILURE_URL = "oauth2.adminUiUrlFailure"

  /** set to true for a provider whose metadata, or the endpoints in it, may be http on another machine */
  const val ALLOW_INSECURE_METADATA = "allow-insecure-metadata"

  /** where a provider's settings live (oauth2.providers.google for oauth2-google), for log messages */
  fun settingsPrefix(providerName: String?): String =
    providers.find { it.name == providerName }?.prefix ?: "oauth2.providers"

  /** what is wrong with the settings for these providers, each naming the setting to fix; empty when nothing is */
  fun problems(providerNames: List<String>, config: (String) -> String? = { FallbackPropertyConfig.getConfig(it) }):
    List<String> {
    val problems = mutableListOf<String>()
    val value = { key: String -> config(key)?.trim()?.takeIf { it.isNotEmpty() } }

    providerNames.filter { name -> providers.none { it.name == name } }.forEach {
      problems.add("oauth2.providers lists `$it`, which isn't a provider FeatureHub has: use one or more of " +
        providers.joinToString(", ") { p -> p.name })
    }

    // the provider is given the callback URL, so it must be a full one
    SettingUrl.problem(REDIRECT_URL, value(REDIRECT_URL))?.let { problems.add(it) }
    listOf(SUCCESS_URL, FAILURE_URL).forEach { key ->
      SettingUrl.pageProblem(key, value(key))?.let { problems.add(it) }
    }

    providers.filter { it.name in providerNames }.forEach { p ->
      val issuer = value("${p.prefix}.issuer")
      val discovers = issuer != null || value("${p.prefix}.metadata-url") != null

      p.required.forEach { setting ->
        val key = "${p.prefix}.$setting"
        if (value(key) == null) {
          if (!(discovers && setting in discoveredSettings)) {
            problems.add("$key must be set, as oauth2.providers lists ${p.name}" +
              if (setting in discoveredSettings) " (or set ${p.prefix}.issuer to find it in the provider's " +
                "authorisation server metadata)" else "")
          }
        }
      }

      // the URL settings, wherever they are set
      p.urls.forEach { setting ->
        val key = "${p.prefix}.$setting"
        value(key)?.let { v -> SettingUrl.problem(key, v)?.let { problems.add(it) } }
      }

      // the metadata says where the client secret goes and whose tokens to trust, so nobody may change it on its way
      if (value("${p.prefix}.$ALLOW_INSECURE_METADATA") != "true") {
        listOf("issuer", "metadata-url").filter { it in p.urls }.forEach { setting ->
          val key = "${p.prefix}.$setting"
          value(key)?.takeIf { SettingUrl.problem(key, it) == null && SettingUrl.insecure(it) }?.let {
            problems.add("$key is http (`${SettingUrl.forLog(it)}`), so what it says could be changed on its way: use " +
              "https, or set ${p.prefix}.$ALLOW_INSECURE_METADATA=true if you trust the network in between")
          }
        }
      }

      // an issuer is a URL with no query or fragment (RFC 8414 2), which its metadata must name exactly
      if (issuer != null) {
        val uri = try { URI.create(issuer) } catch (e: IllegalArgumentException) { null }
        if (uri != null && (uri.rawQuery != null || uri.rawFragment != null)) {
          problems.add("${p.prefix}.issuer (`${SettingUrl.forLog(issuer)}`) can't have a query or fragment: it must be " +
            "the issuer exactly as the provider gives it")
        }
      }
    }

    return problems
  }

  /** what may be wrong with the settings for these providers, but works for some, each naming the setting */
  fun warnings(providerNames: List<String>, config: (String) -> String? = { FallbackPropertyConfig.getConfig(it) }):
    List<String> = providers.filter {
      it.allowsPublicClients && it.name in providerNames && config("${it.prefix}.secret").isNullOrBlank()
    }.map {
      "${it.prefix}.secret isn't set. That's only right if the provider has this client as a public one, with no " +
        "secret: otherwise it refuses every sign-in"
    }

  /**
   * Stops the server, logging each problem, when the settings for these providers are wrong. A callback URL that
   * doesn't end in /oauth/auth is only warned about, as a proxy may serve it at another path.
   */
  fun check(providerNames: List<String>, config: (String) -> String? = { FallbackPropertyConfig.getConfig(it) }) {
    val problems = problems(providerNames, config)

    if (problems.isNotEmpty()) {
      problems.forEach { log.error("OAuth2 is misconfigured: {}", it) }
      throw IllegalStateException("OAuth2 is misconfigured, so FeatureHub can't start: " +
        problems.joinToString("; "))
    }

    warnings(providerNames, config).forEach { log.warn("OAuth2: {}.", it) }

    val redirect = config(REDIRECT_URL)!!.trim().trimEnd('/')
    if (!redirect.endsWith("/oauth/auth")) {
      log.warn("OAuth2: {} is {}, which doesn't end in /oauth/auth. That's only right if a proxy serves " +
        "FeatureHub's /oauth/auth there (and its /oauth/login/ next to it), and it must be the callback URL " +
        "registered with every provider.", REDIRECT_URL, SettingUrl.forLog(redirect))
    }

    log.info("OAuth2: signing in with {}; providers send the browser back to {}", providerNames.joinToString(", "),
      SettingUrl.forLog(redirect))
  }
}
