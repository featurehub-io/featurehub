package io.featurehub.web.security.oauth

import java.net.URI
import java.net.URISyntaxException

/**
 * Checks and logs the URLs in the server's sign-in settings. They can hold a credential (in the user info, or a query
 * parameter such as an API key), so what is logged leaves those out.
 */
object SettingUrl {
  /**
   * a host (a name, which may have an _ as Docker's do, or an IPv6 address in [], which may name its network interface
   * after a %) and perhaps a port
   */
  private val hostAndPort = Regex("^(?:\\[[0-9A-Fa-f:.]+(?:%[0-9A-Za-z_.]+)?]|[^\\[\\]:@]+)(?::([0-9]*))?$")

  /** what is wrong with the setting [key], which must be a full http or https URL, or null when nothing is */
  @JvmStatic
  fun problem(key: String, value: String?): String? {
    val url = value?.trim()
    if (url.isNullOrEmpty()) return "$key must be set"

    // only a value that can't hold a credential is repeated
    val named = if (url.any { it in "@?#" }) key else "$key is `$url`, which"

    val uri = try {
      URI(url)
    } catch (e: URISyntaxException) {
      // its reason, as its message repeats the URL
      return "$named isn't a URL: ${e.reason} at character ${e.index + 1}"
    }

    // not uri.host, which is null when the host has an _
    val host = uri.rawAuthority?.substringAfterLast('@')?.let { hostAndPort.matchEntire(it) }
    if ((uri.scheme?.lowercase() != "http" && uri.scheme?.lowercase() != "https") || host == null) {
      return "$named must be a full http:// or https:// URL, with a host"
    }

    // URI takes any number, but a request to one that isn't a port fails. None (or an empty one) is the scheme's own
    val port = host.groupValues[1]
    if (port.isNotEmpty() && port.toIntOrNull() !in 1..65535) {
      return "$named must have a port from 1 to 65535"
    }

    return null
  }

  /**
   * What is wrong with the setting [key], a page of the Admin UI the browser is sent to when a sign-in ends, or null
   * when nothing is. As well as a full URL it may be a path on this server, starting with a single /: a browser takes
   * one starting with // (or /\, as it reads a \ as a /) as the start of another host's address.
   */
  @JvmStatic
  fun pageProblem(key: String, value: String?): String? {
    val url = value?.trim()
    if (url == null || !url.startsWith("/")) {
      return problem(key, value)?.replace("URL, with a host", "URL, with a host, or a path starting with /")
    }

    if (url.length > 1 && (url[1] == '/' || url[1] == '\\')) {
      val named = if (url.any { it in "@?#" }) key else "$key is `$url`, which"
      return "$named is another host to a browser: give a full http:// or https:// URL, or a path starting with a " +
        "single /"
    }

    return try {
      URI(url)
      null
    } catch (e: URISyntaxException) {
      "$key isn't a URL: ${e.reason} at character ${e.index + 1}"
    }
  }

  /** true for an http URL to another machine, which someone between it and this server could read or change */
  @JvmStatic
  fun insecure(url: String): Boolean {
    val uri = URI(url.trim())
    if (uri.scheme?.lowercase() != "http") return false

    // not uri.host, which is null when the host has an _
    val host = (uri.rawAuthority ?: "").substringAfterLast('@').replace(Regex(":[0-9]*$"), "").lowercase()
    return host != "localhost" && !host.endsWith(".localhost") && host != "[::1]" &&
      !Regex("127(\\.[0-9]{1,3}){3}").matches(host)
  }

  /** a URL as it may be logged: without its user info, query or fragment */
  @JvmStatic
  fun forLog(url: String?): String = try {
    val uri = URI(url!!.trim())
    "${uri.scheme}://${uri.rawAuthority.substringAfterLast('@')}${uri.rawPath ?: ""}"
  } catch (e: Exception) {
    "(not a URL)"
  }
}
