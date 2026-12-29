package io.featurehub.web.security.oauth.providers

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.web.security.oauth.AuthProviderInfo
import io.featurehub.web.security.oauth.SsoLoginContinuation
import jakarta.inject.Inject
import org.glassfish.hk2.api.IterableProvider
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.function.Consumer

data class OAuth2ProviderInfo(
  override val code: String,
  override val exposeOnLoginPage: Boolean,
  override val icon: SSOProviderCustomisation?) : AuthProviderInfo

class OAuth2ProviderManager @Inject constructor(oAuth2Providers: IterableProvider<OAuth2Provider>) :
  OAuth2ProviderDiscovery {
  // the callback the identity provider sends the browser back to, which is always .../oauth/auth
  @ConfigKey("oauth2.redirectUrl")
  protected var redirectUrl: String? = null

  protected var providerMap: MutableMap<String, OAuth2Provider> = HashMap()
  override fun getProvider(id: String?): OAuth2Provider? {
    return providerMap[id]
  }

  override fun getProviderFromState(state: String): OAuth2Provider? {
    val semi = state.indexOf(";")
    return if (semi > 0) {
      getProvider(state.substring(0, semi))
    } else null
  }

  override val providers: Collection<AuthProviderInfo>
    get() = providerMap.map { p -> OAuth2ProviderInfo(p.key, true, p.value.providerIcon()) }

  /**
   * The browser is not sent straight to the identity provider: it goes to our own /oauth/login/{provider} first,
   * which creates the state, binds it to the browser with a cookie and then redirects to the provider. That is
   * what lets the callback reject a code it did not ask for.
   */
  override fun requestRedirectUrl(provider: String): String? {
    if (!providerMap.containsKey(provider)) return null

    // .../oauth/auth -> .../oauth/login/{provider}; a trailing slash on the callback url would otherwise resolve to
    // .../oauth/auth/login/{provider}
    return URI.create(redirectUrl!!.trim().trimEnd('/'))
      .resolve("login/" + URLEncoder.encode(provider, StandardCharsets.UTF_8)).toString()
  }

  override fun authorizationUrl(provider: String, state: String, freshLogin: Boolean): String? {
    val p = providerMap[provider] ?: return null

    // providers that don't support prompt or max_age (GitHub) ignore them, and their own session applies
    return p.requestAuthorizationUrl() + "&state=" + URLEncoder.encode(state, StandardCharsets.UTF_8) +
      (if (freshLogin) "&prompt=login&max_age=0" else "")
  }

  override fun continuingLoginUrl(provider: String, waiting: String): String? =
    requestRedirectUrl(provider)?.let {
      it + "?" + SsoLoginContinuation.WAITING_PARAMETER + "=" + URLEncoder.encode(waiting, StandardCharsets.UTF_8)
    }

  init {
    DeclaredConfigResolver.resolve(this)
    oAuth2Providers.forEach(Consumer { p: OAuth2Provider -> providerMap[p.providerName()] = p })
  }
}
