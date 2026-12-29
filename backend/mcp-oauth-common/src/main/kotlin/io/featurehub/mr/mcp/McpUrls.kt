package io.featurehub.mr.mcp

import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.UriInfo
import java.net.URI

/**
 * The URLs MCP clients are told about, built from the URL the client called (behind a proxy, from its
 * X-Forwarded-Proto and X-Forwarded-Host), so they always match what the client used: a client checks that the
 * protected resource metadata names the URL it connected to.
 */
object McpUrls {
  private val hostPattern = Regex("^[A-Za-z0-9.\\-]+(:\\d{1,5})?$|^\\[[0-9A-Fa-f:.]+\\](:\\d{1,5})?$")

  private fun first(header: String?): String? = header?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

  /** the base URL FeatureHub is served at, with no trailing slash */
  fun base(uriInfo: UriInfo, headers: HttpHeaders): String = base(uriInfo.baseUri) { headers.getHeaderString(it) }

  fun base(baseUri: URI, header: (String) -> String?): String {
    val proto = first(header("X-Forwarded-Proto"))?.lowercase()
      ?.takeIf { it == "https" || it == "http" } ?: baseUri.scheme
    val host = (first(header("X-Forwarded-Host")) ?: header(HttpHeaders.HOST))
      ?.takeIf { hostPattern.matches(it) } ?: baseUri.rawAuthority
    return "$proto://$host${baseUri.rawPath.trimEnd('/')}"
  }

  /**
   * The metadata names URLs built from the request's own headers, so a shared cache must not keep one request's copy
   * for another's
   */
  const val METADATA_CACHE_CONTROL = "private, max-age=300"

  fun resource(base: String) = "$base/mcp"

  /** the MCP authorization server's issuer */
  fun issuer(base: String) = "$base/mcp/oauth"

  fun resourceMetadata(base: String) = "$base/.well-known/oauth-protected-resource/mcp"

  /**
   * Whether a browser's Origin may call the MCP endpoint: one of `allowed` when the operator has listed them
   * (mcp.allowed-origins), otherwise this server's own, as the client called it.
   */
  fun allowedOrigin(origin: String, base: String, allowed: List<String>): Boolean =
    if (allowed.isEmpty()) sameOrigin(origin, base) else allowed.any { sameOrigin(origin, it) }

  /** the origins listed in a comma separated setting */
  fun origins(setting: String?): List<String> =
    setting?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: listOf()

  /** whether a browser's Origin is the same as `base`'s */
  fun sameOrigin(origin: String, base: String): Boolean = try {
    val o = URI(origin)
    val b = URI(base)
    o.scheme.equals(b.scheme, true) && o.host.equals(b.host, true) && effectivePort(o) == effectivePort(b)
  } catch (e: Exception) {
    false
  }

  private fun effectivePort(uri: URI) =
    if (uri.port != -1) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
}
