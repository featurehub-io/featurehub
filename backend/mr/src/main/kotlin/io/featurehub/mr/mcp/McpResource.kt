package io.featurehub.mr.mcp

import io.featurehub.utils.FallbackPropertyConfig
import io.featurehub.db.api.McpScopes
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.api.McpEndpoint
import io.featurehub.mr.auth.AuthHolder
import jakarta.annotation.Priority
import jakarta.inject.Inject
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.GET
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerResponseContext
import jakarta.ws.rs.container.ContainerResponseFilter
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import jakarta.ws.rs.core.UriInfo
import jakarta.ws.rs.ext.Provider
import java.io.InputStream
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

/**
 * The MCP endpoint: Streamable HTTP, one JSON-RPC message per POST and one JSON response, with no server-sent events
 * and no MCP session id. Every server can answer every call, and a call holds its thread only while its tool runs.
 *
 * It takes a SecurityContext, so the admin API's authentication applies to it like any other method; being marked
 * [McpEndpoint], only an MCP access token gets through.
 */
@Path("/mcp")
class McpResource @Inject constructor(private val tools: FeatureHubMcpTools) {
  companion object {
    /** the largest message accepted; every tool's arguments are small */
    const val MAX_BODY_BYTES = 256 * 1024

    private val serverVersion = McpResource::class.java.`package`?.implementationVersion ?: "dev"

    /**
     * The origins (scheme, host and port) a browser may call the MCP endpoint from, comma separated. Unset, only the
     * server's own origin as the request names it, which refuses an ordinary cross-site page but not a DNS rebinding
     * one, as that names the rebound host in both. Set it to the URLs FeatureHub is served at to refuse those too.
     */
    private val allowedOrigins = McpUrls.origins(FallbackPropertyConfig.getConfig("mcp.allowed-origins"))
  }

  private val dispatcher by lazy { McpDispatcher(tools.registry, serverVersion) }

  @POST
  @Consumes(MediaType.APPLICATION_JSON)
  @Produces(MediaType.APPLICATION_JSON)
  @McpEndpoint
  fun message(
    body: InputStream,
    @Context securityContext: SecurityContext,
    @Context headers: HttpHeaders,
    @Context uriInfo: UriInfo,
  ): Response {
    // a page in a browser must not be able to talk to this with someone's token. Without mcp.allowed-origins this only
    // refuses other sites, not a DNS rebinding page (which can't read anyone's token from this server either)
    headers.getHeaderString("Origin")?.let { origin ->
      if (!McpUrls.allowedOrigin(origin, McpUrls.base(uriInfo, headers), allowedOrigins)) {
        return Response.status(Response.Status.FORBIDDEN).type(MediaType.TEXT_PLAIN_TYPE)
          .entity("requests from other sites are refused").build()
      }
    }

    headers.getHeaderString("MCP-Protocol-Version")?.let { version ->
      if (version !in McpDispatcher.supportedVersions) {
        return Response.status(Response.Status.BAD_REQUEST).type(MediaType.APPLICATION_JSON_TYPE)
          .entity(McpDispatcher.error(null, McpDispatcher.INVALID_REQUEST,
            "unsupported MCP-Protocol-Version, this server supports ${McpDispatcher.supportedVersions}")).build()
      }
    }

    val bytes = body.readNBytes(MAX_BODY_BYTES + 1)
    if (bytes.size > MAX_BODY_BYTES) {
      return Response.status(413).type(MediaType.TEXT_PLAIN_TYPE).entity("the message is too large").build()
    }

    val token = (securityContext.userPrincipal as AuthHolder).sessionToken
    val session = token.mcpSession ?: return Response.status(Response.Status.UNAUTHORIZED).build()

    val context = McpRequestContext(
      organisationId = session.organisationId,
      person = session.person,
      sessionId = session.id,
      scope = session.scope,
      client = session.client,
      policy = session.policy,
      securityContext = securityContext,
    )

    return when (val outcome = dispatcher.dispatch(String(bytes, Charsets.UTF_8), context)) {
      is McpDispatcher.Outcome.Accepted -> Response.accepted().build()
      is McpDispatcher.Outcome.Reply -> Response.status(outcome.httpStatus).type(MediaType.APPLICATION_JSON_TYPE)
        .entity(CacheJsonMapper.mapper.writeValueAsString(outcome.body)).build()
    }
  }

  /** there is no stream from the server to the client */
  @GET
  fun stream(): Response = Response.status(Response.Status.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "POST").build()

  /** there is no MCP session to end */
  @DELETE
  fun end(): Response = Response.status(Response.Status.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "POST").build()
}

/** where an MCP client learns how to get a token (RFC 9728) */
@Path("/.well-known")
class McpDiscoveryResource {
  @GET
  @Path("oauth-protected-resource/mcp")
  @Produces(MediaType.APPLICATION_JSON)
  fun protectedResource(@Context headers: HttpHeaders, @Context uriInfo: UriInfo): Response =
    metadata(McpUrls.base(uriInfo, headers))

  /** for clients that look at the root rather than under the resource's path */
  @GET
  @Path("oauth-protected-resource")
  @Produces(MediaType.APPLICATION_JSON)
  fun rootProtectedResource(@Context headers: HttpHeaders, @Context uriInfo: UriInfo): Response =
    metadata(McpUrls.base(uriInfo, headers))

  private fun metadata(base: String): Response =
    Response.ok(mapOf(
      "resource" to McpUrls.resource(base),
      "authorization_servers" to listOf(McpUrls.issuer(base)),
      "scopes_supported" to McpScopes.oauthNames,
      "bearer_methods_supported" to listOf("header"),
      "resource_name" to "FeatureHub",
    )).header("Cache-Control", McpUrls.METADATA_CACHE_CONTROL).build()
}

/**
 * A 401 from the MCP endpoint tells the client where to find out how to log in (RFC 9728), whichever check refused
 * it, including the authentication done before the endpoint runs. It names no scope: a client asks for the scope a
 * challenge names, so naming one would cap every connection at it; without one, it asks for the metadata's
 * `scopes_supported`, and the person's groups decide what they get.
 */
@Provider
@Priority(100)
class McpChallengeFilter : ContainerResponseFilter {
  override fun filter(request: ContainerRequestContext, response: ContainerResponseContext) {
    if (response.status != 401) return
    val path = request.uriInfo.path.trim('/')
    if (path != "mcp") return

    val base = McpUrls.base(request.uriInfo.baseUri) { request.getHeaderString(it) }
    response.headers.putSingle(HttpHeaders.WWW_AUTHENTICATE,
      "Bearer resource_metadata=\"${McpUrls.resourceMetadata(base)}\"")
  }

}
