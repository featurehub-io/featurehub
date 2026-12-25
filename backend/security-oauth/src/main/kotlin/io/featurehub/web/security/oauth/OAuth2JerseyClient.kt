package io.featurehub.web.security.oauth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.web.security.oauth.OAuth2LoginException.Companion.forLog
import io.featurehub.web.security.oauth.OAuth2LoginException.Companion.safeCode
import io.featurehub.web.security.oauth.providers.OAuth2Provider
import jakarta.inject.Inject
import jakarta.ws.rs.ProcessingException
import jakarta.ws.rs.client.Client
import jakarta.ws.rs.client.Entity
import jakarta.ws.rs.core.Form
import jakarta.ws.rs.core.MediaType
import org.slf4j.LoggerFactory
import java.util.*

class OAuth2JerseyClient @Inject constructor(protected val client: Client) : OAuth2Client {
  // the url we pass to the POST to confirm we are who we say we are
  @ConfigKey("oauth2.redirectUrl")
  protected var redirectUrl: String? = null

  /**
   * Exchanges the code the provider sent the browser back with for the person's tokens. When the provider refuses,
   * or can't be reached, this logs what went wrong and which setting is likely to be the cause, and throws an
   * [OAuth2LoginException] saying what kind of problem it was. It never logs the code or the secret.
   */
  override fun requestAccess(code: String?, provider: OAuth2Provider): AuthClientResult? {
    val form = Form()
    form.param("grant_type", "authorization_code")
    form.param("client_id", provider.clientId)

    if (!provider.isSecretInHeader()) {
      form.param("client_secret", provider.clientSecret)
    }

    form.param("redirect_uri", redirectUrl)
    form.param("code", code)
    val tokenUrl = provider.requestTokenUrl()
    val target = client.target(tokenUrl)
    var request = target.request()

    provider.enhanceTokenRequest(request, form)
    val entity = Entity.entity(form, MediaType.APPLICATION_FORM_URLENCODED_TYPE)

    if (provider.isSecretInHeader()) {
      val code = "${provider.clientId}:${provider.clientSecret}"
      request = request.header("Authorization",
        "Basic " + Base64.getEncoder().encodeToString(code.toByteArray()))
    }

    val name = provider.providerName()

    val response = try {
      request
        .accept(MediaType.APPLICATION_JSON)
        .post(entity)
    } catch (e: ProcessingException) {
      log.error("OAuth2 {}: couldn't reach its token endpoint {} to finish a sign-in ({}). Check the token URL is " +
        "right and that this server can reach it: DNS, an outgoing proxy, a firewall or the TLS certificate.",
        name, tokenUrl, rootCause(e))
      throw OAuth2LoginException(OAuth2FailureReason.UNREACHABLE, null, "the token endpoint can't be reached", e)
    }

    val status = response.status
    val body = try {
      response.readEntity(String::class.java)
    } catch (e: Exception) {
      null
    }
    val json = parse(body)
    val error = json?.get("error")?.takeIf { it.isTextual }?.asText()

    // GitHub answers 200 with an error in the body, so a success is a 2xx with no error
    if (status in 200..299 && error == null) {
      val result = json?.let {
        try {
          mapper.treeToValue(it, AuthClientResult::class.java)
        } catch (e: Exception) {
          null
        }
      }

      if (result == null || (result.accessToken == null && result.idToken == null)) {
        log.error("OAuth2 {}: its token endpoint {} answered {} but not with tokens (JSON with an access_token or " +
          "id_token). Check the token URL is the provider's token endpoint. It answered: {}", name, tokenUrl, status,
          forLog(body))
        throw OAuth2LoginException(OAuth2FailureReason.CONFIGURATION, null, "the token endpoint sent no tokens")
      }

      return result
    }

    val description = json?.get("error_description")?.takeIf { it.isTextual }?.asText()
    val refusal = refusal(error, status, provider)
    log.error("OAuth2 {}: its token endpoint {} refused to finish a sign-in (HTTP {}, error `{}`: {}). {}",
      name, tokenUrl, status, forLog(error ?: "none"), forLog(description ?: body ?: "no description"),
      refusal.second)

    throw OAuth2LoginException(refusal.first, safeCode(error), "the token endpoint refused the code")
  }

  /** what kind of failure a token endpoint's error is, and what to check for it */
  private fun refusal(error: String?, status: Int, provider: OAuth2Provider): Pair<OAuth2FailureReason, String> {
    val settings = OAuth2ConfigCheck.settingsPrefix(provider.providerName())
    val clientHint = "The provider doesn't accept the client id `${provider.clientId}` or its secret: check " +
      "$settings.id and $settings.secret are the ones the provider has for this application (and that the secret " +
      "hasn't expired)."
    val redirectHint = "check ${OAuth2ConfigCheck.REDIRECT_URL} (`$redirectUrl`) is exactly a callback URL " +
      "registered with the provider for this client."

    return when (error) {
      "invalid_client", "incorrect_client_credentials" -> OAuth2FailureReason.CONFIGURATION to clientHint
      "unauthorized_client" -> OAuth2FailureReason.CONFIGURATION to
        "The provider doesn't let client `${provider.clientId}` sign people in with the authorization code flow: " +
          "allow it for the client, and check $settings.id is the right client."
      "redirect_uri_mismatch" -> OAuth2FailureReason.CONFIGURATION to
        ("The callback URL doesn't match: " + redirectHint)
      "invalid_grant", "bad_verification_code" -> OAuth2FailureReason.CODE_REFUSED to
        ("The code was refused: it expired, was used twice (the browser went back or reloaded) or wasn't made for " +
          "this callback URL. If every sign-in fails like this, $redirectHint")
      "unsupported_grant_type" -> OAuth2FailureReason.CONFIGURATION to
        "The provider doesn't let this client use the authorization code flow: allow it for the client."
      "invalid_scope" -> OAuth2FailureReason.CONFIGURATION to
        "The provider doesn't allow the scopes FeatureHub asks for: check the client may use them."
      "invalid_request" -> OAuth2FailureReason.CONFIGURATION to
        "The provider says the request is missing something or has something wrong: its description says what."
      "temporarily_unavailable", "server_error" -> OAuth2FailureReason.UNREACHABLE to
        "The provider had a problem of its own: try again later."
      null -> when {
        status == 401 || status == 403 -> OAuth2FailureReason.CONFIGURATION to clientHint
        status == 404 || status == 405 -> OAuth2FailureReason.CONFIGURATION to
          "There is no token endpoint at that URL: check the provider's token URL."
        status >= 500 -> OAuth2FailureReason.UNREACHABLE to "The provider had a problem of its own: try again later."
        else -> OAuth2FailureReason.CONFIGURATION to "Check the provider's settings in $settings."
      }
      else -> OAuth2FailureReason.CONFIGURATION to "Check the provider's settings in $settings and its description."
    }
  }

  private fun parse(body: String?): JsonNode? {
    if (body.isNullOrBlank()) return null
    return try {
      mapper.readTree(body)?.takeIf { it.isObject }
    } catch (e: Exception) {
      null
    }
  }

  private fun rootCause(e: Throwable): String {
    val root = generateSequence(e) { it.cause }.last()
    return "${root.javaClass.simpleName}: ${root.message}"
  }

  companion object {
    private val log = LoggerFactory.getLogger(OAuth2JerseyClient::class.java)
    private val mapper = ObjectMapper()
  }

  init {
    DeclaredConfigResolver.resolve(this)
  }
}
