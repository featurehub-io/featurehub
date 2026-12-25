package io.featurehub.mr.mcp.oauth

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.McpAuthorisationApi
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpSigningKey
import io.featurehub.jersey.config.CacheJsonMapper
import jakarta.inject.Inject
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** a client that may ask to connect: registered here, or described by its client id metadata document */
data class McpClient @JvmOverloads constructor(
  val clientId: String,
  val name: String,
  val redirectUris: List<String>,
  /** the client id is the URL of a metadata document the client's own site served */
  val fromMetadataDocument: Boolean,
  /**
   * For a client registered here, who it was registered with, when the server registering it said: a server that is
   * several authorisation servers in one keeps a client to the one it registered with. Null when none was given, and
   * for a metadata document.
   */
  val audience: String? = null,
) {
  /**
   * What is known about the client once its code goes to [redirectUri]. Over https to a named site, only that site can
   * receive the code, so the client is that site (or, for a metadata document, the document's URL). A loopback or app
   * redirect, or https to localhost or an IP address, could be any program on someone's machine or network, so nothing
   * is verified. For an app's link, its scheme is kept, as superusers choose which they trust.
   */
  fun info(redirectUri: String): McpClientInfo {
    val uri = URI.create(redirectUri)
    val host = McpRedirects.redirectHost(uri)
    val verified = McpRedirects.isVerifiable(uri)
    val identifier = when {
      !verified -> null
      fromMetadataDocument -> clientId
      else -> host
    }
    return McpClientInfo(clientId, name, identifier, host, verified)
  }
}

/** where an authorisation server may send a code: RFC 8252 for native apps, and https for everything else */
object McpRedirects {
  const val MAX_LENGTH = 1000
  private val loopbackHosts = setOf("localhost", "127.0.0.1", "[::1]", "::1")
  private val refusedSchemes = McpClientInfo.REFUSED_SCHEMES
  private val schemePattern = Regex("^[a-z][a-z0-9+.-]*$")

  /**
   * Whether [redirectUri] is a good redirect to the person's own computer: http or https to a loopback address or
   * localhost, which can't be verified as an https site can, as desktop and editor assistants use. Not an app's link:
   * that only says an app opens the redirect, not that the code stays with it, as a browser's own schemes
   * (`x-safari-https:`, `googlechromes:`) open a website. Nothing can tell which those are, so an app's link is only let
   * in when superusers trust its scheme. A redirect URI that isn't good isn't local, and nor is https to another IP
   * address, which could be anywhere. The same as [McpClientInfo.local] for the client [McpClient.info] makes from it.
   */
  fun isLocal(redirectUri: String?): Boolean {
    if (redirectUri == null || problem(redirectUri) != null) return false
    val uri = URI(redirectUri)
    return !isVerifiable(uri) && linkOf(uri) == null && McpClientInfo.isLocalHost(redirectHost(uri))
  }

  /** whether a code sent to [redirectUri] certainly goes to this computer: http or https to a loopback address or localhost */
  fun isThisComputer(redirectUri: String?): Boolean = isLocal(redirectUri)

  /**
   * For a redirect to a native app's own scheme, the kind of link its app opens, as far as its host: `cursor://host` or
   * `vscode:`. Null for http and https, or no good redirect.
   */
  fun appLink(redirectUri: String?): String? {
    if (redirectUri == null || problem(redirectUri) != null) return null
    return linkOf(URI(redirectUri))
  }

  private fun linkOf(uri: URI): String? {
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme == "http" || scheme == "https") return null
    return scheme + ":" + (uri.rawAuthority?.let { "//$it" } ?: "")
  }

  /**
   * What a redirect's receiver is called, as a session keeps it: its host, or for an app's link, the link as far as its
   * host (`cursor://anysphere.cursor-mcp`, `vscode:`), so its scheme can be checked whenever the session is used
   */
  fun redirectHost(uri: URI): String = (linkOf(uri) ?: uri.host ?: uri.scheme ?: "unknown").lowercase()

  /**
   * The client [clientId] as far as anything is known before its metadata is fetched, when [redirectUri] is a good
   * redirect that can't be verified: where it receives access, and nothing verified. Null otherwise.
   */
  fun unverifiedClient(clientId: String, redirectUri: String?): McpClientInfo? {
    if (redirectUri == null || problem(redirectUri) != null) return null
    val uri = URI(redirectUri)
    if (isVerifiable(uri)) return null
    return McpClientInfo(clientId, clientId, null, redirectHost(uri), false)
  }

  /**
   * Whether only one site can receive a code sent to [uri]: https to a host name. Not localhost (`*.localhost` too) or
   * an IP address, which whatever is listening on someone's machine or network could be.
   */
  fun isVerifiable(uri: URI): Boolean {
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
    return host != "localhost" && !host.endsWith(".localhost") && !host.startsWith("[") &&
      !ipv4Literal.matches(host)
  }

  // the forms a browser reads as an IPv4 address: decimal, octal or hex parts, one to four of them (127.1, 0x7f000001)
  private val ipv4Literal = Regex("^(0x[0-9a-f]*|[0-9]+)(\\.(0x[0-9a-f]*|[0-9]+)){0,3}$")

  fun isLoopback(uri: URI) = uri.scheme.equals("http", ignoreCase = true) && uri.host?.lowercase() in loopbackHosts

  /** why this can't be a redirect URI, or null when it can */
  fun problem(redirectUri: String): String? {
    if (redirectUri.length > MAX_LENGTH) return "a redirect URI is too long"
    val uri = try {
      URI(redirectUri)
    } catch (e: Exception) {
      return "a redirect URI isn't a URI"
    }
    val scheme = uri.scheme?.lowercase() ?: return "a redirect URI must be absolute"
    if (uri.rawFragment != null) return "a redirect URI can't have a fragment"
    if (uri.rawUserInfo != null) return "a redirect URI can't have a user name or password"
    // `myapp:callback` can't have the code added to it as a query: a native app's URI has a path, as in `myapp:/callback`
    // (RFC 8252 7.1)
    if (uri.isOpaque) return "a redirect URI needs a path after its scheme, such as $scheme:/callback"
    return when {
      scheme == "https" -> if (uri.host.isNullOrEmpty()) "an https redirect URI needs a host" else null
      scheme == "http" -> if (isLoopback(uri)) null else "an http redirect URI must be to this computer (localhost)"
      scheme in refusedSchemes || !schemePattern.matches(scheme) -> "a redirect URI can't use $scheme:"
      else -> null // a native app's own scheme, such as cursor:
    }
  }

  /**
   * Whether [given] is one of the registered redirect URIs: exactly, except that a loopback one may use any port, as
   * native apps pick a free port each time (RFC 8252 7.3).
   */
  fun allowed(registered: List<String>, given: String): Boolean {
    if (given in registered) return true
    val uri = try {
      URI(given)
    } catch (e: Exception) {
      return false
    }
    if (!isLoopback(uri) || uri.rawFragment != null || uri.rawUserInfo != null) return false
    return registered.any {
      val r = try {
        URI(it)
      } catch (e: Exception) {
        null
      }
      r != null && isLoopback(r) && r.host.equals(uri.host, ignoreCase = true) && r.rawPath == uri.rawPath &&
        r.rawQuery == uri.rawQuery
    }
  }
}

/**
 * Dynamic client registration with nothing stored: a registered client's id holds its name and redirect URIs, signed
 * with a key of this server's, so anyone may register without filling the database, and any server can check it.
 */
class McpClientRegistrations @Inject constructor(private val api: McpAuthorisationApi) {
  companion object {
    const val PREFIX = "fhc_"
    const val MAX_CLIENT_ID = 2000
    const val MAX_NAME = 100
    const val MAX_REDIRECTS = 10
    private val mapper = CacheJsonMapper.mapper
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private val keysRefresh = Duration.ofMinutes(1)
  }

  var clock: Clock = Clock.systemUTC()

  private data class Keys(val keys: List<McpSigningKey>, val at: Instant)

  private val keys = AtomicReference<Keys?>(null)

  /** the keys, read again at most once a minute when one we don't know turns up */
  fun signingKeys(unknownKeyId: String? = null): List<McpSigningKey> {
    val now = clock.instant()
    val current = keys.get()
    if (current != null && (unknownKeyId == null || current.keys.any { it.keyId == unknownKeyId } ||
        current.at.plus(keysRefresh).isAfter(now))) {
      return current.keys
    }
    val loaded = Keys(api.signingKeys(), now)
    keys.set(loaded)
    return loaded.keys
  }

  private fun sign(key: McpSigningKey, data: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key.secret, "HmacSHA256"))
    return encoder.encodeToString(mac.doFinal(data.toByteArray(StandardCharsets.UTF_8)))
  }

  /** an HMAC of [data] with the newest key, and whether one was made with any key */
  fun mac(data: String): String = signingKeys().first().let { it.keyId + "." + sign(it, data) }

  fun macMatches(data: String, mac: String): Boolean {
    val keyId = mac.substringBefore('.', "")
    val key = signingKeys(keyId).firstOrNull { it.keyId == keyId } ?: return false
    return MessageDigest.isEqual(mac.toByteArray(StandardCharsets.UTF_8),
      (keyId + "." + sign(key, data)).toByteArray(StandardCharsets.UTF_8))
  }

  /**
   * A client id for a new registration. [audience], when given, is kept in it (signed like the rest), so the
   * registration can be accepted only where it was made: see [McpClient.audience].
   *
   * @throws IllegalArgumentException with what is wrong with the registration
   */
  @JvmOverloads
  fun register(name: String?, redirectUris: List<String>, audience: String? = null): McpClient {
    val clientName = name?.trim()?.takeIf { it.isNotEmpty() } ?: "AI assistant"
    if (clientName.length > MAX_NAME) throw IllegalArgumentException("client_name is too long")
    if (redirectUris.isEmpty()) throw IllegalArgumentException("redirect_uris is required")
    if (redirectUris.size > MAX_REDIRECTS) throw IllegalArgumentException("too many redirect_uris")
    redirectUris.forEach { uri -> McpRedirects.problem(uri)?.let { throw IllegalArgumentException(it) } }

    val fields = mutableMapOf<String, Any>("n" to clientName, "r" to redirectUris, "t" to clock.instant().epochSecond)
    audience?.let { fields["a"] = it }
    val payload = encoder.encodeToString(mapper.writeValueAsBytes(fields))
    val clientId = PREFIX + payload + "." + mac(PREFIX + payload)
    if (clientId.length > MAX_CLIENT_ID) throw IllegalArgumentException("the redirect URIs are too long")
    return McpClient(clientId, clientName, redirectUris.toList(), false, audience)
  }

  /** a client this server registered, or null if the id isn't one, or has been changed */
  fun registered(clientId: String): McpClient? {
    if (!clientId.startsWith(PREFIX) || clientId.length > MAX_CLIENT_ID) return null
    val payload = clientId.substringBefore('.')
    val mac = clientId.substringAfter('.', "")
    if (mac.isEmpty() || !macMatches(payload, mac)) return null
    return try {
      val node = mapper.readTree(decoder.decode(payload.removePrefix(PREFIX)))
      McpClient(clientId, node.get("n").asText(), node.get("r").map(JsonNode::asText), false,
        node.get("a")?.takeIf { it.isTextual }?.asText())
    } catch (e: Exception) {
      null
    }
  }
}
