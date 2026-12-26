package io.featurehub.web.security.oauth

import io.featurehub.web.security.oauth.providers.SSOProviderCustomisation
import jakarta.inject.Inject
import org.glassfish.hk2.api.IterableProvider

interface AuthProviderInfo {
  /**
   * the unique code for this provider
   */
  val code: String

  /**
   * true only if you want this url shown on the login page, otherwise not. It can respond to a
   * request for a login, but will not show in the list.
   */
  val exposeOnLoginPage: Boolean

  /**
   * any login page customisation. If this is null, it is assumed the login page knows how to deal with the
   * "code" (e.g. google, microsoft, github)
   */
  val icon: SSOProviderCustomisation?
}

// this is an opaque pairing of the auth provider info and the method to get a redirect url
// this may need to be revisited when supporting SAML
interface AuthProviderSource {
  val authInfo: AuthProviderInfo
  val redirectUrl: String?
  val code: String

  /** where to start a login that carries on [waiting] afterwards (see [SsoLoginContinuation]), if this provider can */
  fun continuingLoginUrl(waiting: String): String?
}

// oauth and blank - these have a number of providers under them. saml would also be under this.
interface SSOProviderCollection {
  val providers: Collection<AuthProviderInfo>
  fun requestRedirectUrl(provider: String): String?

  /**
   * Where to start a login with this provider that carries on [waiting] afterwards (see [SsoLoginContinuation]),
   * asking the provider to authenticate the person again, or null if it can't.
   */
  fun continuingLoginUrl(provider: String, waiting: String): String? = null
}

interface AuthProviderCollection {
  val providers: List<AuthProviderSource>
  val codes: List<String>
  fun find(code: String): AuthProviderSource?
}

class NoAuthProviders : AuthProviderCollection {
  override val providers: List<AuthProviderSource>
    get() = listOf()

  override val codes: List<String>
    get() = listOf()

  override fun find(code: String): AuthProviderSource? {
   return null
  }
}

class AuthProviders @Inject constructor(ssoProvidersCollection: IterableProvider<SSOProviderCollection>
) : AuthProviderCollection {
  inner class InternalAuthProviderSource(override val authInfo: AuthProviderInfo, private val ssoProviderCollection: SSOProviderCollection) : AuthProviderSource {
    override val redirectUrl: String?
      get() = ssoProviderCollection.requestRedirectUrl(code)

    override val code: String
      get() = authInfo.code

    override fun continuingLoginUrl(waiting: String): String? = ssoProviderCollection.continuingLoginUrl(code, waiting)
  }

  private val collections: List<SSOProviderCollection> = ssoProvidersCollection.toList()

  // asked for each time, as a collection can gain a provider while the server runs: a SAML one whose metadata couldn't
  // be fetched when it started
  override val providers: List<AuthProviderSource>
    get() = collections.flatMap { ap -> ap.providers.map { InternalAuthProviderSource(it, ap) } }.sortedBy { it.code }
  override val codes: List<String>
    get() = providers.map { p -> p.code }

  override fun find(code: String): AuthProviderSource? {
    return providers.find { it.code == code }
  }
}
