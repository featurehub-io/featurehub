package io.featurehub.web.security.saml

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import cd.connect.jersey.prometheus.Prometheus
import com.onelogin.saml2.authn.SamlResponse
import com.onelogin.saml2.settings.Saml2Settings
import io.featurehub.utils.FeatureHubConfig
import io.featurehub.web.security.oauth.SSOCompletionListener
import io.featurehub.web.security.oauth.SsoLoginContinuation
import io.featurehub.web.security.oauth.VerifiedSsoLogin
import jakarta.inject.Inject
import jakarta.ws.rs.*
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriInfo
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import com.onelogin.saml2.util.Constants
import com.onelogin.saml2.util.Util
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant

interface FeatureHubSamlResponse {
  fun isValid(): Boolean

  /** valid, and answering this request (the library checks InResponseTo, including in the subject confirmation) */
  fun isValid(requestId: String): Boolean
  fun getNameId(): String

  fun getAttributes(): Map<String, List<String>>

  fun getValidationException(): java.lang.Exception

  /** the request this answers, or null for an unsolicited (IdP-initiated) response */
  fun inResponseTo(): String?

  /** the assertion's id, or the response's when it has none, to refuse a replay */
  fun replayId(): String?

  /** when the assertion stops being accepted, or null if it doesn't say */
  fun notOnOrAfter(): Instant?

  /** when the person authenticated at the IdP (the AuthnStatement's AuthnInstant), or null if it doesn't say */
  fun authnInstant(): Instant?
}

class FeatureHubSamlResponseImpl(settings: Saml2Settings,
                                 private val payload: String) : SamlResponse(settings,
  settings.spAssertionConsumerServiceUrl.toExternalForm(), payload), FeatureHubSamlResponse {

  override fun inResponseTo(): String? = inResponseToOf(payload)

  companion object {
    /**
     * The InResponseTo of a base64 SAML response, or null when it has none. The library doesn't expose it, so it is read
     * from the response element with the library's hardened parser (no external entities).
     */
    @JvmStatic
    fun inResponseToOf(payload: String): String? {
      val document = Util.loadXML(String(Util.base64decoder(payload), StandardCharsets.UTF_8)) ?: return null
      return document.documentElement?.getAttribute("InResponseTo")?.takeIf { it.isNotBlank() }
    }
  }

  override fun replayId(): String? = assertionId?.takeIf { it.isNotBlank() } ?: id?.takeIf { it.isNotBlank() }

  override fun authnInstant(): Instant? = try {
    // from the assertion the signature covers, decrypted when it was encrypted
    queryAssertion("/saml:AuthnStatement")?.let { nodes ->
      (0 until nodes.length).mapNotNull { (nodes.item(it) as? org.w3c.dom.Element)?.getAttribute("AuthnInstant") }
        .filter { it.isNotBlank() }.map { Instant.parse(it) }.maxOrNull()
    }
  } catch (e: Exception) {
    null
  }

  override fun notOnOrAfter(): Instant? =
    assertionNotOnOrAfter?.mapNotNull { it?.millis }?.maxOrNull()?.let { Instant.ofEpochMilli(it) }
}

/** an AuthnRequest: the URL to send the browser to, and the request's id */
data class SamlAuthnRequest(val url: String, val id: String)

interface SamlImplementationProvider {
  fun decodeResponse(config: SamlServiceProviderConfig, payload: String): FeatureHubSamlResponse
  fun createRequest(config: SamlServiceProviderConfig): SamlAuthnRequest
}

class SamlResponseProviderImpl : SamlImplementationProvider {
  override fun decodeResponse(config: SamlServiceProviderConfig, payload: String): FeatureHubSamlResponse {
    val settings = config.saml2Settings()

    return FeatureHubSamlResponseImpl(settings, payload)
  }

  override fun createRequest(config: SamlServiceProviderConfig): SamlAuthnRequest {
    return SamlRequestGenerator(config).createRequest()
  }
}

@Path("/saml")
class SamlResource @Inject constructor(
  private val samlSources: SamlConfigSources,
  private val completionListener: SSOCompletionListener,
  private val samlImplProvider: SamlImplementationProvider,
  private val requestStore: SamlRequestStore,
  private val continuation: SsoLoginContinuation,
  @FeatureHubConfig("saml.adminUiUrlSuccess", required = true) private val samlSuccessUrl: String,
  @FeatureHubConfig("saml.adminUiUrlFailure", required = true) private val samlFailureUrl: String
) {
  private val log: Logger = LoggerFactory.getLogger(SamlResource::class.java)

  @ConfigKey("saml.misconfigured-url")
  var samlMisconfiguredUrl: String? = "https://docs.featurehub.io/featurehub/latest/identity.html#_saml"

  var clock: Clock = Clock.systemUTC()

  /** the request's URIs (a proxy, from Jersey), so what a login carries on can name this server */
  @field:Context
  var uriInfo: UriInfo? = null

  companion object {
    /** an assertion that doesn't say when it expires is remembered this long, to refuse a replay */
    val defaultAssertionLifetime: Duration = Duration.ofMinutes(10)
    /** and one that does is remembered at most this long */
    val maximumAssertionLifetime: Duration = Duration.ofDays(1)
    /** java-saml still accepts an assertion this long after its NotOnOrAfter, so it is remembered that much longer */
    val allowedClockDrift: Duration = Duration.ofSeconds(Constants.ALOWED_CLOCK_DRIFT.toLong())

    fun loginKey(requestId: String) = "saml:$requestId"
  }

  init {
    DeclaredConfigResolver.resolve(this)
  }

  /**
   * The identity provider posts its response here. A response signs the person in straight away only when this
   * browser started the login ([SamlBrowserBinding]); otherwise the person is asked first. As the provider's post comes
   * from its own site, this browser's cookies aren't sent with it: the response is first posted again from this page,
   * where they are. Nothing about the login (its request, its assertion) is used up until it signs in.
   */
  @POST
  @Path("/{registrationId}/sso")
  @Prometheus(name = "saml_sso", help = "SAML SSO Endpoint")
  @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
  fun receiveSamlPayload(
    @FormParam(SamlPages.RESPONSE_FIELD) samlPayload: String?,
    @PathParam("registrationId") registrationId: String,
    @Context headers: HttpHeaders?,
    @FormParam(SamlPages.CONFIRM_FIELD) confirmToken: String?,
  ) : Response {
    if (samlPayload.isNullOrBlank()) {
      throw NotAuthorizedException("expecting SAMLResponse in form and did not receive one")
    }

    val samlSource =
      samlSources.getSourceFromRegistrationId(registrationId) ?: throw NotAuthorizedException("No such registration id")

    // if we have no organisation, we need to insist they go back to the start
    if (!completionListener.initialAppSetupComplete()) {
      return Response.status(302).location(URI.create(samlFailureUrl)).build()
    }

    try {
      val binding = SamlBrowserBinding(samlSource)

      if (!binding.postedFromHere(headers)) {
        // a Continue from another site is refused outright: it can only be someone else's page posting it
        if (confirmToken != null) {
          log.warn("SAML login to {} refused: its Continue didn't come from this server's page", registrationId)
          return Response.status(302).location(URI.create(samlFailureUrl)).build()
        }

        // already posted again from here, but the browser (or a proxy that strips its headers) doesn't say so: posting
        // it again would go round forever
        if (uriInfo?.queryParameters?.containsKey(SamlPages.REPOSTED_PARAMETER) == true) {
          log.warn("SAML login to {} refused: the browser's post from this server's page had neither a Sec-Fetch-Site " +
            "of same-origin nor this server's Origin. Check a proxy doesn't remove or change those headers, and that " +
            "{} is the URL browsers use for this server", registrationId, binding.assertionConsumerUrl)
          return Response.status(302).location(URI.create(samlFailureUrl)).build()
        }

        return SamlPages.repost(binding.assertionConsumerUrl, samlPayload)
      }

      val samlResponse = samlImplProvider.decodeResponse(samlSource, samlPayload)
      // an unsolicited (IdP-initiated) response, such as from an app tile, has no InResponseTo and is accepted for an
      // ordinary login. One that answers a request must answer one this server sent, and only once.
      val inResponseTo = samlResponse.inResponseTo()
      val valid = if (inResponseTo == null) samlResponse.isValid() else samlResponse.isValid(inResponseTo)
      if (valid) {
        val now = clock.instant()
        val email = samlResponse.getNameId()

        if (!matchEmail(email, samlSource.mustMatchEmailDomains)) {
          log.warn("Invalid email address {} to provider {} and emails {}", email,
            samlSource.samlProviderName, samlSource.mustMatchEmailDomains)
          return Response.status(302).location(URI.create(samlFailureUrl)).build()
        }

        val attributes = samlResponse.getAttributes()

        log.trace("SAML attributes are {}", attributes)

        val displayName = attributes.get("urn:oid:2.16.840.1.113730.3.1.241")?.first()
        val firstName = attributes.get("urn:oid:2.5.4.42")?.first()
        val lastName = attributes.get("urn:oid:2.5.4.4")?.first()

        val name = if (displayName == null) {
          if (firstName == null || lastName == null) {
            log.warn("SAML is misconfigured, required attributes are missing: {}", attributes)
            return Response.status(302).location(URI.create(samlMisconfiguredUrl!!)).build()
          }

          "${firstName} ${lastName}"
        } else displayName

        if (confirmToken != null) {
          if (!binding.confirmed(headers, confirmToken)) {
            log.warn("SAML login to {} refused: its Continue came from another browser, was used, or has expired",
              registrationId)
            return Response.status(302).location(URI.create(samlFailureUrl)).build()
          }
        } else if (!binding.startedHere(headers, inResponseTo) && !binding.remembers(headers, email, now)) {
          // the login didn't start in this browser, and its person hasn't said yes to this one: ask them
          val token = SamlBrowserBinding.newToken()
          return SamlPages.confirm(binding.assertionConsumerUrl, samlPayload, token, samlSource.signInTo, email,
            samlFailureUrl, binding.confirmCookie(token))
        }

        // requests and assertions are recorded under the source's own name, not the path's, which a source may look up
        // ignoring case: otherwise each spelling of the path would be a new key for the same assertion
        val canonical = samlSource.samlProviderName
        if (inResponseTo != null && !requestStore.answerRequest(inResponseTo, canonical, now)) {
          log.warn("SAML response to {} refused: it answers a request this server didn't send, has expired, or was " +
            "already answered", registrationId)
          return Response.status(302).location(URI.create(samlFailureUrl)).build()
        }

        // the request is answered first, so if recording the assertion fails for another reason than a replay (the
        // database is unreachable, say) the person signs in again: rare, and it keeps each step a single statement
        if (!recordAssertion(samlResponse, canonical, now)) {
          log.warn("SAML response to {} refused: its assertion has already been used", registrationId)
          return Response.status(302).location(URI.create(samlFailureUrl)).build()
        }

        // what this login used is cleared, whether or not the person is then let in
        val used = listOfNotNull(confirmToken?.let { binding.clearConfirmCookie(it) },
          inResponseTo?.let { binding.clearStartCookie(it) })
        // once they are, this browser remembers that its person signs in as them through this provider, so a tile asks once
        val finished = { response: Response ->
          withCookies(response, if (refused(response)) used else used + listOfNotNull(binding.rememberCookie(email, now)))
        }

        // only a response to a request this server sent (and that nothing has answered before) can carry on something
        // waiting on a login; an unsolicited one is always an ordinary login
        if (inResponseTo != null && headers != null) {
          continuation.completed(loginKey(inResponseTo), VerifiedSsoLogin(email, name, registrationId,
            samlSource.userMustExist, samlResponse.authnInstant(), uriInfo?.baseUri), headers)?.let {
            return finished(it)
          }
        }

        return finished(completionListener.successfulCompletion(
          email, name,
          samlSource.userMustExist, samlFailureUrl, samlSuccessUrl, registrationId
        ))
      } else {
        log.warn("SAML login request failed", samlResponse.getValidationException())
      }
    } catch (e: java.lang.Exception) {
      log.error("failed", e)
    }

    return Response.status(302).location(URI.create(samlFailureUrl)).build()
  }

  /** the login was good, but the person isn't let in: an error page, or sent to the failure page */
  private fun refused(response: Response): Boolean =
    response.status >= 400 || response.location == URI.create(samlFailureUrl)

  private fun withCookies(response: Response, cookies: List<NewCookie>): Response =
    if (cookies.isEmpty()) response else Response.fromResponse(response).cookie(*cookies.toTypedArray()).build()

  /** @return false for a replay, or an assertion with nothing to identify it by */
  private fun recordAssertion(samlResponse: FeatureHubSamlResponse, registrationId: String, now: Instant): Boolean {
    val id = samlResponse.replayId() ?: return false
    val latest = now.plus(maximumAssertionLifetime)
    // remembered for as long as java-saml would still accept it, its clock drift included
    val expires = (samlResponse.notOnOrAfter()?.plus(allowedClockDrift) ?: now.plus(defaultAssertionLifetime)).let {
      if (it.isAfter(latest)) {
        log.warn("SAML assertion from {} is valid until {}, but is remembered for {} only: after that it could be " +
          "replayed. Ask the provider to shorten the assertion's NotOnOrAfter.", registrationId, it, maximumAssertionLifetime)
        latest
      } else if (it.isBefore(now)) now.plus(defaultAssertionLifetime) else it
    }
    // the same id from two IdPs is two assertions
    return requestStore.recordAssertion("$registrationId:$id", expires, now)
  }

  protected fun matchEmail(email: String, mustMatchEmailDomains: List<String>): Boolean {
    val pos = email.indexOf("@")

    if (pos <= 0 || (pos +1) == email.length) { // bogus email
      return false
    }

    if (mustMatchEmailDomains.isEmpty()) { return true }

    val domain = email.substring(pos+1).lowercase()
    return mustMatchEmailDomains.contains(domain)
  }

  /**
   * Starts a login: records the request and sends the browser to the identity provider. The login button and a
   * continuing login send the browser here. When the person started it themselves (from this server's own page, or a
   * typed or bookmarked link), the browser is given a cookie for the request, so its response signs in without asking.
   */
  @GET
  @Path("/{registrationId}/auth")
  @Prometheus(name = "saml_auth_redirect", help = "SAML Redirect URL")
  fun authRedirect(
    @PathParam("registrationId") registrationId: String,
    @QueryParam(SsoLoginContinuation.WAITING_PARAMETER) waiting: String?,
    @Context headers: HttpHeaders?,
  ): Response {
    val config =
      samlSources.getSourceFromRegistrationId(registrationId) ?: throw NotAuthorizedException("No such registration id")

    try {
      val request = samlImplProvider.createRequest(config)
      // every request asks the IdP to authenticate the person again (ForceAuthn)
      if (waiting != null && (headers == null || !continuation.starting(waiting, loginKey(request.id), headers,
          uriInfo?.baseUri))) {
        log.warn("SAML login refused: what it was started for has gone, or was started in another browser")
        return Response.status(302).location(URI.create(samlFailureUrl)).build()
      }
      // under the source's own name, as the response comes back to its assertion consumer URL
      requestStore.recordSent(request, config.samlProviderName, clock.instant())
      val redirect = Response.status(302).location(URI.create(request.url)).header("Cache-Control", "no-store")
      // something waiting on the login has already checked this browser started it
      if (waiting != null || SamlBrowserBinding.startedByThisBrowser(headers)) {
        redirect.cookie(SamlBrowserBinding(config).startCookie(request.id))
      }
      return redirect.build()
    } catch (e: Exception) {
      log.error("Unable to create issuer request", e)
      throw BadRequestException()
    }
  }

  /*
   * This is only used for testing in our circumstance
   */
  @GET
  @Path("/{registrationId}/metadata")
  @Produces(MediaType.TEXT_PLAIN)
  @Prometheus(name = "saml_metadata", help = "SAML Metadata API")
  fun metadata(@PathParam("registrationId") registrationId: String): Response {
    val samlSource =
      samlSources.getSourceFromRegistrationId(registrationId) ?: throw NotAuthorizedException("No such registration id")

    try {
      return Response.status(200).entity(samlSource.saml2Settings().spMetadata).build()
    } catch (e: Exception) {
      throw BadRequestException()
    }
  }
}
