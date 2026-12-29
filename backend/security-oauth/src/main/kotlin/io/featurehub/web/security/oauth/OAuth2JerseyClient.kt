package io.featurehub.web.security.oauth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.web.security.oauth.SsoFailure.forLog
import io.featurehub.web.security.oauth.SsoFailure.safeCode
import io.featurehub.web.security.oauth.providers.OAuth2Provider
import jakarta.inject.Inject
import jakarta.ws.rs.ProcessingException
import jakarta.ws.rs.client.Client
import jakarta.ws.rs.client.Entity
import jakarta.ws.rs.core.Form
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import org.slf4j.LoggerFactory
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.*

class OAuth2JerseyClient @Inject constructor(protected val client: Client) : OAuth2Client {
  // the url we pass to the POST to confirm we are who we say we are
  @ConfigKey("oauth2.redirectUrl")
  protected var redirectUrl: String? = null

  /**
   * Exchanges the code the provider sent the browser back with for the person's tokens. When the provider refuses,
   * or can't be reached, this logs what went wrong and which setting is likely to be the cause, and throws an
   * [OAuth2LoginException] saying what kind of problem it was. It never logs the code, the secret, the answer's body
   * (which can hold the tokens) or the parts of a URL that can hold a credential. The provider's error and description
   * are logged without any of those they repeat.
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
      request = request.header("Authorization", "Basic " + basicCredentials(provider))
    }

    val name = provider.providerName()
    val loggedUrl = SettingUrl.forLog(tokenUrl)

    val response = try {
      request
        .accept(MediaType.APPLICATION_JSON)
        .post(entity)
    } catch (e: ProcessingException) {
      log.error("OAuth2 {}: couldn't reach its token endpoint {} to finish a sign-in ({}). Check the token URL is " +
        "right and that this server can reach it: DNS, an outgoing proxy, a firewall or the TLS certificate.",
        name, loggedUrl, rootCause(e, tokenUrl))
      throw OAuth2LoginException(SsoFailureReason.UNREACHABLE, null, "the token endpoint can't be reached", e)
    }

    val status = response.status
    val body = try {
      response.readEntity(String::class.java)
    } catch (e: Exception) {
      // a refusal's status says enough without its body; a success is no use without it
      if (status in 200..299) {
        log.error("OAuth2 {}: its token endpoint {} answered {}, but the rest of its answer couldn't be read ({}). " +
          "Try again: if it keeps happening, check what is between this server and the provider.", name, loggedUrl,
          status, rootCause(e, tokenUrl))
        throw OAuth2LoginException(SsoFailureReason.UNREACHABLE, null, "the token endpoint's answer broke off", e)
      }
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
          "id_token). Check the token URL is the provider's token endpoint. It answered with {}.", name, loggedUrl,
          status, describe(response, body, json))
        throw OAuth2LoginException(SsoFailureReason.CONFIGURATION, null, "the token endpoint sent no tokens")
      }

      return result
    }

    val description = json?.get("error_description")?.takeIf { it.isTextual }?.asText()
    val refusal = refusal(error, status, provider)
    val redact = redactor(code, provider, json)
    log.error("OAuth2 {}: its token endpoint {} refused to finish a sign-in (HTTP {}, error `{}`: {}). {}",
      name, loggedUrl, status, forLog(error?.let(redact) ?: "none"),
      forLog(description?.let(redact)) ?: ("no description, " + describe(response, body, json)),
      refusal.second)

    throw OAuth2LoginException(refusal.first, safeCode(error?.let(redact)), "the token endpoint refused the code")
  }

  /**
   * Takes the credentials of a sign-in out of what the provider said about it: the code and the secret it was sent, and
   * any tokens in its answer, as they are or URL-encoded. Its text can say anything, so may repeat them.
   */
  private fun redactor(code: String?, provider: OAuth2Provider, json: JsonNode?): (String) -> String {
    val tokens = listOf("access_token", "id_token", "refresh_token").mapNotNull { name ->
      json?.get(name)?.takeIf { it.isTextual }?.asText()
    }
    val credentials = (listOfNotNull(code, provider.clientSecret) + tokens).filter { it.isNotBlank() }.flatMap {
      val encoded = URLEncoder.encode(it, StandardCharsets.UTF_8)
      listOf(it, encoded, encoded.replace("+", "%20"))
    } + basicCredentials(provider)

    return { text -> redact(text, credentials.distinct()) }
  }

  /** [text] with each of [credentials] replaced; ones that overlap are replaced together, so no part of either is left */
  private fun redact(text: String, credentials: List<String>): String {
    // the case is ignored as an encoded character can be %2F or %2f
    val found = credentials.flatMap { credential ->
      generateSequence(text.indexOf(credential, 0, ignoreCase = true)) { text.indexOf(credential, it + 1, ignoreCase = true) }
        .takeWhile { it >= 0 }.map { it to it + credential.length }
    }.sortedBy { it.first }

    val redacted = StringBuilder()
    var end = 0
    for ((from, to) in found) {
      if (from >= end) redacted.append(text, end, from).append("[redacted]")
      end = maxOf(end, to)
    }
    return redacted.append(text, end, text.length).toString()
  }

  private fun basicCredentials(provider: OAuth2Provider): String =
    Base64.getEncoder().encodeToString("${provider.clientId}:${provider.clientSecret}".toByteArray())

  /** what kind of failure a token endpoint's error is, and what to check for it */
  private fun refusal(error: String?, status: Int, provider: OAuth2Provider): Pair<SsoFailureReason, String> {
    val settings = OAuth2ConfigCheck.settingsPrefix(provider.providerName())
    val clientHint = "The provider doesn't accept the client id `${provider.clientId}` or its secret: check " +
      "$settings.id and $settings.secret are the ones the provider has for this application (and that the secret " +
      "hasn't expired)."
    val redirectHint = "check ${OAuth2ConfigCheck.REDIRECT_URL} (`${SettingUrl.forLog(redirectUrl)}`) is exactly a callback URL " +
      "registered with the provider for this client."

    return when (error) {
      "invalid_client", "incorrect_client_credentials" -> SsoFailureReason.CONFIGURATION to clientHint
      "unauthorized_client" -> SsoFailureReason.CONFIGURATION to
        "The provider doesn't let client `${provider.clientId}` sign people in with the authorization code flow: " +
          "allow it for the client, and check $settings.id is the right client."
      "redirect_uri_mismatch" -> SsoFailureReason.CONFIGURATION to
        ("The callback URL doesn't match: " + redirectHint)
      "invalid_grant", "bad_verification_code" -> SsoFailureReason.CODE_REFUSED to
        ("The code was refused: it expired, was used twice (the browser went back or reloaded) or wasn't made for " +
          "this callback URL. If every sign-in fails like this, $redirectHint")
      "unsupported_grant_type" -> SsoFailureReason.CONFIGURATION to
        "The provider doesn't let this client use the authorization code flow: allow it for the client."
      "invalid_scope" -> SsoFailureReason.CONFIGURATION to
        "The provider doesn't allow the scopes FeatureHub asks for: check the client may use them."
      "invalid_request" -> SsoFailureReason.CONFIGURATION to
        "The provider says the request is missing something or has something wrong: its description says what."
      "temporarily_unavailable", "server_error" -> SsoFailureReason.UNREACHABLE to
        "The provider had a problem of its own: try again later."
      null -> when {
        status == 401 || status == 403 -> SsoFailureReason.CONFIGURATION to clientHint
        status == 404 || status == 405 -> SsoFailureReason.CONFIGURATION to
          "There is no token endpoint at that URL: check the provider's token URL."
        status >= 500 -> SsoFailureReason.UNREACHABLE to "The provider had a problem of its own: try again later."
        else -> SsoFailureReason.CONFIGURATION to "Check the provider's settings in $settings."
      }
      else -> SsoFailureReason.CONFIGURATION to "Check the provider's settings in $settings and its description."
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

  /** what an answer was like, without repeating any of its values: they can be the tokens */
  private fun describe(response: Response, body: String?, json: JsonNode?): String = when {
    body.isNullOrBlank() -> "an empty body"
    json != null -> "a JSON object with the fields ${forLog(json.fieldNames().asSequence().toList().toString())}"
    else -> "${body.length} characters of ${forLog(response.getHeaderString("Content-Type") ?: "no content type", 100)} " +
      "that isn't a JSON object"
  }

  /** the cause of a failed request; some name the URL in full, which can hold a credential */
  private fun rootCause(e: Throwable, tokenUrl: String): String {
    val root = generateSequence(e) { it.cause }.last()
    return "${root.javaClass.simpleName}: ${root.message?.replace(tokenUrl, SettingUrl.forLog(tokenUrl))}"
  }

  companion object {
    private val log = LoggerFactory.getLogger(OAuth2JerseyClient::class.java)
    private val mapper = ObjectMapper()
  }

  init {
    DeclaredConfigResolver.resolve(this)
  }
}
