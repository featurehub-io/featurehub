package io.featurehub.web.security.saml

import cd.connect.jersey.prometheus.Prometheus
import com.onelogin.saml2.authn.SamlResponse
import com.onelogin.saml2.settings.Saml2Settings
import io.featurehub.utils.FeatureHubConfig
import io.featurehub.web.security.oauth.SSOCompletionListener
import io.featurehub.web.security.oauth.SsoFailure
import io.featurehub.web.security.oauth.SsoFailure.forLog
import io.featurehub.web.security.oauth.SsoFailureReason
import io.featurehub.utils.FallbackPropertyConfig
import com.onelogin.saml2.exception.ValidationError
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

    const val DISPLAY_NAME = "urn:oid:2.16.840.1.113730.3.1.241"
    const val FIRST_NAME = "urn:oid:2.5.4.42"
    const val LAST_NAME = "urn:oid:2.5.4.4"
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
    val samlSource = samlSources.getSourceFromRegistrationId(registrationId)
    if (samlSource == null) {
      if (samlSources.isUnreachable(registrationId)) return unreachable(registrationId)
      log.warn("SAML response sent to /saml/{}/sso, but there is no SAML provider called `{}`. The identity " +
        "provider's assertion consumer (ACS) URL for FeatureHub must be <sp.base-url>/saml/<provider>/sso, with the " +
        "provider's name as FeatureHub has it, in the same case", forLog(registrationId), forLog(registrationId))
      return failure(SsoFailureReason.CONFIGURATION)
    }

    if (samlPayload.isNullOrBlank()) {
      log.warn("SAML {}: the browser was sent to the assertion consumer URL without a SAMLResponse. The identity " +
        "provider must POST its response there (the HTTP-POST binding)", samlSource.samlProviderName)
      return failure(SsoFailureReason.CONFIGURATION)
    }

    // if we have no organisation, we need to insist they go back to the start
    if (!completionListener.initialAppSetupComplete()) {
      log.warn("SAML {}: sign-in refused, FeatureHub hasn't been set up yet", samlSource.samlProviderName)
      return failure(SsoFailureReason.NOT_SET_UP)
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
      if (!valid) {
        return invalidResponse(samlSource, samlResponse.getValidationException())
      }

      val now = clock.instant()
      val email = samlResponse.getNameId()

      if (!isEmail(email)) {
        log.warn("SAML {}: the response's NameID isn't an email address. Set the identity provider to send the " +
          "person's email address as the NameID, in the emailAddress format", samlSource.samlProviderName)
        return failure(SsoFailureReason.NO_IDENTITY)
      }

      if (!matchEmail(email, samlSource.mustMatchEmailDomains)) {
        log.warn("Invalid email address {} to provider {} and emails {}", email,
          samlSource.samlProviderName, samlSource.mustMatchEmailDomains)
        // signed in, but may not use FeatureHub
        return Response.status(302).location(URI.create(samlFailureUrl)).build()
      }

      val attributes = samlResponse.getAttributes()

      log.trace("SAML attributes are {}", attributes)

      val displayName = attributes.get(DISPLAY_NAME)?.firstOrNull()
      val firstName = attributes.get(FIRST_NAME)?.firstOrNull()
      val lastName = attributes.get(LAST_NAME)?.firstOrNull()

      val name = if (displayName == null) {
        if (firstName == null || lastName == null) {
          // the attribute names, not their values: they are the person's details
          log.warn("SAML {} is misconfigured: the response has no displayName ({}) attribute, nor both givenName " +
            "({}) and sn ({}), for the person's name. Its attributes are: {}", samlSource.samlProviderName,
            DISPLAY_NAME, FIRST_NAME, LAST_NAME, attributes.keys.sorted())
          return misconfiguredAttributes()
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

      // nothing is used up until here, so a login the person is asked about can still go ahead when they say yes.
      // Requests and assertions are recorded under the source's own name, not the path's, which a source may look up
      // ignoring case: otherwise each spelling of the path would be a new key for the same assertion
      val canonical = samlSource.samlProviderName
      if (inResponseTo != null && !requestStore.answerRequest(inResponseTo, canonical, now)) {
        log.warn("SAML response to {} refused: it answers a request this server didn't send, has expired, or was " +
          "already answered", registrationId)
        return failure(SsoFailureReason.EXPIRED)
      }

      // the request is answered first, so if recording the assertion fails for another reason than a replay (the
      // database is unreachable, say) the person signs in again: rare, and it keeps each step a single statement
      if (!recordAssertion(samlResponse, canonical, now)) {
        log.warn("SAML response to {} refused: its assertion has already been used", registrationId)
        return failure(SsoFailureReason.EXPIRED)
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
    } catch (e: ValidationError) {
      // the library throws, rather than finding the response invalid, for one it can't read or decrypt, or that has no
      // NameID
      return invalidResponse(samlSource, e)
    } catch (e: java.lang.Exception) {
      log.error("SAML {}: signing in failed unexpectedly", samlSource.samlProviderName, e)
    }

    return failure(SsoFailureReason.ERROR)
  }

  /**
   * A response the library refused: logged with what was wrong and the setting (or the identity provider's setting)
   * to check, and the failure page told what kind of problem it was.
   */
  private fun invalidResponse(source: SamlServiceProviderConfig, e: Exception?): Response {
    val name = source.samlProviderName
    val code = (e as? ValidationError)?.errorCode
    val (acs, entityId) = try {
      val settings = source.saml2Settings()
      settings.spAssertionConsumerServiceUrl?.toExternalForm() to settings.spEntityId
    } catch (ex: Exception) {
      null to null
    }

    val (reason, hint) = when (code) {
      ValidationError.STATUS_CODE_IS_NOT_SUCCESS -> SsoFailureReason.PROVIDER_REFUSED to
        "The identity provider refused the sign-in: often the person isn't assigned to the FeatureHub application there."
      ValidationError.INVALID_SIGNATURE, ValidationError.INVALID_SIGNED_ELEMENT, ValidationError.WRONG_SIGNED_ELEMENT,
      ValidationError.KEY_ALGORITHM_ERROR, ValidationError.NO_SIGNATURE_FOUND -> SsoFailureReason.CONFIGURATION to
        "The signature doesn't check out with the identity provider's certificate in its metadata: the metadata " +
        "(saml.$name.idp.metadata-file, idp.metadata-text or what idp.entity-id serves) is out of date or for another " +
        "application, or the provider signs with an algorithm FeatureHub refuses (SHA-1)."
      ValidationError.NO_SIGNED_MESSAGE, ValidationError.WRONG_NUMBER_OF_SIGNATURES_IN_RESPONSE,
      ValidationError.WRONG_NUMBER_OF_SIGNATURES -> SsoFailureReason.CONFIGURATION to
        "FeatureHub needs the whole response signed: set the identity provider to sign the response (or the response " +
        "and the assertion), not only the assertion."
      ValidationError.WRONG_DESTINATION, ValidationError.EMPTY_DESTINATION, ValidationError.WRONG_SUBJECTCONFIRMATION ->
        SsoFailureReason.CONFIGURATION to
        "The identity provider sent it for another URL than FeatureHub's assertion consumer URL `$acs`: set the " +
        "provider's ACS (reply) URL to that, or fix saml.$name.sp.base-url, which it is made from."
      ValidationError.WRONG_AUDIENCE -> SsoFailureReason.CONFIGURATION to
        "The response is meant for another service: set the identity provider's audience (SP entity ID) to " +
        "`$entityId`, or fix saml.$name.sp.base-url, which it is made from."
      ValidationError.WRONG_ISSUER, ValidationError.ISSUER_NOT_FOUND_IN_ASSERTION,
      ValidationError.ISSUER_MULTIPLE_IN_RESPONSE -> SsoFailureReason.CONFIGURATION to
        "The response doesn't come from the identity provider in the metadata FeatureHub has: check " +
        "saml.$name.idp.entity-id and the metadata are this provider's."
      ValidationError.ASSERTION_EXPIRED, ValidationError.ASSERTION_TOO_EARLY, ValidationError.RESPONSE_EXPIRED,
      ValidationError.SESSION_EXPIRED -> SsoFailureReason.EXPIRED to
        "The response is out of date (or from the future): if every sign-in fails like this, check this server's " +
        "clock and the identity provider's agree."
      ValidationError.WRONG_INRESPONSETO -> SsoFailureReason.EXPIRED to
        "It answers another sign-in request than the one it says it does."
      ValidationError.NO_NAMEID, ValidationError.EMPTY_NAMEID -> SsoFailureReason.NO_IDENTITY to
        "The response has no NameID: set the identity provider to send the person's email address as the NameID."
      ValidationError.NO_ENCRYPTED_ASSERTION, ValidationError.NO_ENCRYPTED_NAMEID,
      ValidationError.MISSING_ENCRYPTED_ELEMENT, ValidationError.KEYINFO_NOT_FOUND_IN_ENCRYPTED_DATA,
      ValidationError.ENCRYPTED_ATTRIBUTES -> SsoFailureReason.CONFIGURATION to
        "The response's encryption doesn't match: the identity provider must encrypt with the certificate in " +
        "saml.$name.sp.x509-cert (or not encrypt at all)."
      else -> SsoFailureReason.CONFIGURATION to
        "Check the identity provider's settings for FeatureHub match saml.$name (ACS URL `$acs`, entity ID `$entityId`)."
    }

    log.warn("SAML {}: the response was refused ({}). {}", name, forLog(e?.message ?: "no reason given", 500), hint)
    return failure(reason, code?.let { "saml-$it" })
  }

  private fun unreachable(registrationId: String): Response {
    log.warn("SAML {}: sign-in refused, as the identity provider's metadata couldn't be fetched yet: see the error when " +
      "this server started", forLog(registrationId))
    return failure(SsoFailureReason.UNREACHABLE)
  }

  private fun failure(reason: SsoFailureReason, detail: String? = null): Response =
    Response.status(302).location(URI.create(SsoFailure.url(samlFailureUrl, reason, detail))).build()

  /** saml.misconfigured-url when it is set, otherwise the failure page, saying the provider didn't give a name */
  private fun misconfiguredAttributes(): Response {
    val explicit = FallbackPropertyConfig.getConfig("saml.misconfigured-url")
    return if (explicit != null) Response.status(302).location(URI.create(explicit)).build()
      else failure(SsoFailureReason.NO_IDENTITY)
  }

  private fun isEmail(email: String?): Boolean {
    val pos = email?.indexOf("@") ?: return false
    return pos > 0 && pos + 1 < email.length
  }

  /** the login was good, but the person isn't let in: an error page, or sent to the failure page */
  private fun refused(response: Response): Boolean =
    response.status >= 400 || response.location?.toString()?.startsWith(samlFailureUrl) == true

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
    val config = samlSources.getSourceFromRegistrationId(registrationId)
    if (config == null) {
      if (samlSources.isUnreachable(registrationId)) return unreachable(registrationId)
      log.warn("SAML sign-in asked for provider `{}`, which isn't a SAML provider FeatureHub has",
        forLog(registrationId))
      return failure(SsoFailureReason.CONFIGURATION)
    }

    try {
      val request = samlImplProvider.createRequest(config)
      // every request asks the IdP to authenticate the person again (ForceAuthn)
      if (waiting != null && (headers == null || !continuation.starting(waiting, loginKey(request.id), headers,
          uriInfo?.baseUri))) {
        log.warn("SAML login refused: what it was started for has gone, or was started in another browser")
        return failure(SsoFailureReason.EXPIRED)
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
      log.error("SAML {}: couldn't make a sign-in request for the identity provider. Check its metadata has a " +
        "single sign-on URL and that saml.{}.sp.private-key is a PKCS#8 private key", config.samlProviderName,
        config.samlProviderName, e)
      return failure(SsoFailureReason.CONFIGURATION)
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
