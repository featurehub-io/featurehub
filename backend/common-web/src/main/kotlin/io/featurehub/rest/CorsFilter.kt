package io.featurehub.rest

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import jakarta.annotation.Priority
import jakarta.ws.rs.container.*
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.Provider
import java.io.IOException
import java.util.*
import kotlin.collections.HashSet

@Provider
@PreMatching
@Priority(1000)
class CorsFilter : ContainerRequestFilter, ContainerResponseFilter {
  @ConfigKey("jersey.cors.headers")
  var allowedHeaders: List<String> = listOf()
  @ConfigKey("jersey.cors.expose-headers")
  var configExposeHeaders: List<String> = listOf()
  @ConfigKey("jersey.cors.timeout")
  var headerTimeout: Int? = 86400

  private val headers: String
  private val exposeHeaders: String

  init {
    DeclaredConfigResolver.resolve(this)
    val actualHeaders: Set<String> = HashSet(allowedHeaders.map { it.lowercase() })
      .plus("baggage").plus("if-none-match").plus("etag").plus("x-requested-with")
      .plus("authorization").plus("content-type").plus("accept-version").plus("content-md5")
      .plus("csrf-token").plus("x-ijt").plus("cache-control").plus("x-featurehub")
      // an MCP client in a browser sends these after initialising (see mcp.allowed-origins)
      .plus("mcp-protocol-version").plus("mcp-session-id").plus("last-event-id")

//    headers = java.lang.String.join(",", actualHeaders)
    headers = actualHeaders.joinToString(separator = ",")

    // if maintenance mode is being shown, we need to tell folks we are feeding out these extra headers as well, so the UI is allowed
    // to access them
    val maintenanceHeaders = if (MaintenanceNotificationFilter.wireFilterCheck()) MaintenanceNotificationFilter.corsHeaders else emptyList()
    val actualExposeHeaders: Set<String> = HashSet(configExposeHeaders.map { it.lowercase() })
      .plus("etag").plus("cache-control").plus(maintenanceHeaders).plus("retry-after")
      .plus("x-fh-admin-ui-minimum") // the oldest Admin UI the server works with, see AdminUiLevelFilter
      // an MCP client in a browser reads where to log in from a 401's challenge
      .plus("www-authenticate").plus("mcp-session-id")

    exposeHeaders = actualExposeHeaders.joinToString(separator = ",")
  }

  /**
   * Method for ContainerRequestFilter.
   */
  @Throws(IOException::class)
  override fun filter(request: ContainerRequestContext) {

    // If it's a preflight request, we abort the request with
    // a 200 status, and the CORS headers are added in the
    // response filter method below.
    if (isPreflightRequest(request)) {
      request.abortWith(Response.ok().build())
      return
    }
  }

  /**
   * A preflight request is an OPTIONS request
   * with an Origin header.
   */
  private fun isPreflightRequest(request: ContainerRequestContext): Boolean {
    return (request.getHeaderString("Origin") != null
      && request.method.equals("OPTIONS", ignoreCase = true))
  }

  /**
   * Method for ContainerResponseFilter.
   *
   * Every response gets the same `Access-Control-Allow-Origin: *` and `Access-Control-Expose-Headers`, whether or
   * not the request had an `Origin` header. Because they never depend on the request, a cache or proxy that stores a
   * response fetched without `Origin` (by a server-side SDK, curl or a health check) still hands browsers a response
   * they accept, and no `Vary: Origin` is needed.
   */
  override fun filter(request: ContainerRequestContext, response: ContainerResponseContext) {
    // Only preflight requests need these. `Access-Control-Allow-Credentials` is not sent: browsers never send
    // credentials to a wildcard origin, so it had no effect.
    if (isPreflightRequest(request)) {
      response.headers.putSingle(
        "Access-Control-Allow-Methods",
        "GET, POST, PUT, DELETE, OPTIONS, HEAD"
      )
      response.headers.putSingle("Access-Control-Max-Age", "${headerTimeout}")
      response.headers.putSingle("Access-Control-Allow-Headers", headers)
    }

    response.headers.putSingle("Access-Control-Expose-Headers", exposeHeaders)
    response.headers.putSingle("Access-Control-Allow-Origin", "*")
  }
}
