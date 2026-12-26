package io.featurehub.web.security.saml

import io.featurehub.web.security.oauth.SsoCookies
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.NewCookie
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Ties a SAML login to the browser it arrives in, so a response for someone's own account can't be pushed into another
 * person's browser (login CSRF).
 *
 * The identity provider posts its response from its own site, so the cookies set here (SameSite=Lax) aren't sent with
 * it. [SamlResource] posts the response again from this server's own page, where they are, and then a response signs
 * in without asking only when:
 * - this browser started the login, from this server's pages (or a typed or bookmarked link): [startCookie];
 * - or the person already said yes to signing in as this person, through this provider, in this browser:
 *   [rememberCookie].
 *
 * Otherwise the person is asked first, and their Continue must come from this server's page in this browser
 * ([confirmCookie]).
 */
class SamlBrowserBinding(private val config: SamlServiceProviderConfig) {
  companion object {
    const val START_COOKIE = "fh-saml-start"
    const val REMEMBER_COOKIE = "fh-saml-login"
    const val CONFIRM_COOKIE = "fh-saml-confirm"
    const val HOST_PREFIX = "__Host-"
    const val SEC_FETCH_SITE = "Sec-Fetch-Site"

    /** how long the person has to press Continue */
    val confirmLifetime: Duration = Duration.ofMinutes(5)

    /** how long a browser remembers that its person said yes to a provider */
    val rememberLifetime: Duration = Duration.ofDays(30)

    private const val ID_CHARS_IN_NAME = 16
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    /** what a cookie's name may hold of an id: letters, digits, - and _ */
    private fun nameSafe(text: String) = text.filter { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }

    /** a URL's origin as a browser sends it: without its default port. URL, not URI, whose host is null for one with _ */
    fun originOf(url: String): String? = try {
      val parsed = URL(url.trim())
      if (parsed.host.isNullOrEmpty()) null
      else "${parsed.protocol.lowercase()}://${parsed.host.lowercase()}" +
        (if (parsed.port == -1 || parsed.port == parsed.defaultPort) "" else ":" + parsed.port)
    } catch (e: Exception) {
      null
    }

    /**
     * A login that starts here counts as this browser's own when its person asked for it: from this server's own page
     * (same-origin), or by typing or opening a bookmark (none), which another site can't make a browser do.
     */
    fun startedByThisBrowser(headers: HttpHeaders?): Boolean =
      headers?.getHeaderString(SEC_FETCH_SITE)?.trim()?.lowercase() in setOf("same-origin", "none")

    fun newToken(): String = ByteArray(32).also { random.nextBytes(it) }.let { encoder.encodeToString(it) }

    fun same(a: String?, b: String?): Boolean =
      a != null && b != null && MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))
  }

  /** where the identity provider posts its response */
  val assertionConsumerUrl: String = config.saml2Settings().spAssertionConsumerServiceUrl.toExternalForm()

  private val secure = SsoCookies.secure(assertionConsumerUrl)

  /**
   * Whether a POST came from this server's own page: the browser says so, or (one that doesn't send Sec-Fetch-Site)
   * its Origin is the assertion consumer's.
   */
  fun postedFromHere(headers: HttpHeaders?): Boolean {
    if (headers == null) return false
    val site = headers.getHeaderString(SEC_FETCH_SITE)?.trim()?.lowercase()
    if (site != null) return site == "same-origin"
    val origin = headers.getHeaderString("Origin")?.trim() ?: return false
    return originOf(assertionConsumerUrl)?.let { originOf(origin) == it } == true
  }

  private fun cookieName(name: String) = if (secure) HOST_PREFIX + name else name

  /** __Host- cookies must have path /; otherwise they are scoped to the SAML endpoints (/saml/) */
  private fun cookiePath(): String = if (secure) "/" else try {
    URI.create(assertionConsumerUrl).resolve("..").rawPath.ifEmpty { "/" }
  } catch (e: Exception) {
    "/"
  }

  private fun cookie(name: String, value: String, maxAge: Duration): NewCookie =
    NewCookie.Builder(cookieName(name))
      .value(value)
      .path(cookiePath())
      .maxAge(maxAge.seconds.toInt())
      .httpOnly(true)
      .secure(secure)
      // sent on this server's own pages, and on top-level navigations to it, but never on a POST from another site
      .sameSite(NewCookie.SameSite.LAX)
      .build()

  private fun cookieValue(headers: HttpHeaders?, name: String): String? = headers?.cookies?.get(cookieName(name))?.value

  // each login has its own, so two at once (two tabs) don't overwrite each other
  private fun startName(requestId: String) = START_COOKIE + "-" + nameSafe(requestId).takeLast(ID_CHARS_IN_NAME)

  /** set when this browser starts a login: the request it sent */
  fun startCookie(requestId: String): NewCookie = cookie(startName(requestId), requestId, SamlRequestStore.requestTtl())

  fun startedHere(headers: HttpHeaders?, requestId: String?): Boolean =
    requestId != null && same(cookieValue(headers, startName(requestId)), requestId)

  fun clearStartCookie(requestId: String): NewCookie = cookie(startName(requestId), "", Duration.ZERO)

  // each question has its own, so two at once (two tabs, or two providers) don't overwrite each other
  private fun confirmName(token: String) = CONFIRM_COOKIE + "-" + nameSafe(token).takeLast(ID_CHARS_IN_NAME)

  /** set when the person is asked: their Continue must carry the same token */
  fun confirmCookie(token: String): NewCookie = cookie(confirmName(token), token, confirmLifetime)

  fun confirmed(headers: HttpHeaders?, token: String?): Boolean =
    token != null && same(cookieValue(headers, confirmName(token)), token)

  fun clearConfirmCookie(token: String): NewCookie = cookie(confirmName(token), "", Duration.ZERO)

  // one per provider: a browser remembers the last person who signed in through it
  private fun rememberName() = REMEMBER_COOKIE + "-" + sha256(config.samlProviderName).take(ID_CHARS_IN_NAME)

  /** remembers in this browser that its person signs in as [email] through this provider */
  fun rememberCookie(email: String, now: Instant): NewCookie? {
    val expires = now.plus(rememberLifetime).epochSecond
    val mac = mac(remembered(email, expires)) ?: return null
    return cookie(rememberName(), encoder.encodeToString(email.toByteArray(StandardCharsets.UTF_8)) + ".$expires.$mac",
      rememberLifetime)
  }

  /** whether this browser's person already said yes to signing in as [email] through this provider */
  fun remembers(headers: HttpHeaders?, email: String, now: Instant): Boolean {
    val parts = cookieValue(headers, rememberName())?.split('.') ?: return false
    if (parts.size != 3) return false
    val stored = try {
      String(decoder.decode(parts[0]), StandardCharsets.UTF_8)
    } catch (e: IllegalArgumentException) {
      return false
    }
    val expires = parts[1].toLongOrNull() ?: return false
    if (!stored.equals(email, ignoreCase = true) || expires <= now.epochSecond) return false
    return same(mac(remembered(stored, expires)), parts[2])
  }

  private fun remembered(email: String, expires: Long) = "${config.samlProviderName}\n${email.lowercase()}\n$expires"

  /**
   * Signed with a key derived from the service provider's private key: every server already has it, and nobody else
   * does. Null if the key can't be read, so nothing is remembered and the person is asked each time.
   */
  private fun mac(data: String): String? {
    val secret = config.spPrivateKey.encoded ?: return null
    val key = hmac(secret, "featurehub saml remembered login".toByteArray(StandardCharsets.UTF_8))
    return encoder.encodeToString(hmac(key, data.toByteArray(StandardCharsets.UTF_8)))
  }

  private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").let {
      it.init(SecretKeySpec(key, "HmacSHA256"))
      it.doFinal(data)
    }

  private fun sha256(text: String) = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
