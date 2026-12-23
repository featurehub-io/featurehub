package io.featurehub.mr

import jakarta.annotation.Priority
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerRequestFilter
import jakarta.ws.rs.container.ContainerResponseContext
import jakarta.ws.rs.container.ContainerResponseFilter
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.Provider

/**
 * Makes an Admin UI page that was loaded before an upgrade, and is no longer safe to use after it, reload. See
 * docs/machine-usage/admin-ui-reload.md for when to raise [MINIMUM_LEVEL].
 *
 * Every Management API response says the lowest level of Admin UI this server works with, and a page below it asks the
 * person to reload. A page also sends its own level, so that something it saves before it has noticed is refused.
 * Anything that sends no level (scripts, SDKs, an Admin UI from before there were levels) is left alone.
 */
@Provider
@Priority(500) // before authentication, the page has to be reloaded whoever is using it
class AdminUiLevelFilter(private val minimumLevel: Int) : ContainerRequestFilter, ContainerResponseFilter {
  constructor() : this(MINIMUM_LEVEL)

  override fun filter(request: ContainerRequestContext) {
    if (!isManagementApi(request) || request.method.uppercase() in READ_METHODS) return

    val level = levelOf(request) ?: return

    if (level < minimumLevel) {
      request.abortWith(
        Response.status(Response.Status.PRECONDITION_FAILED)
          .type("text/plain")
          .entity("FeatureHub has been upgraded, reload the Admin UI to continue").build()
      )
    }
  }

  override fun filter(request: ContainerRequestContext, response: ContainerResponseContext) {
    if (isManagementApi(request)) {
      response.headers.putSingle(MINIMUM_LEVEL_HEADER, minimumLevel.toString())
    }
  }

  // party-server serves the Edge API as well, which has nothing to do with the Admin UI. An application built on this
  // one can serve the Management API under a longer path, so mr-api doesn't have to come first.
  private fun isManagementApi(request: ContainerRequestContext) =
    "/${request.uriInfo.path}".contains("/mr-api/")

  /**
   * Sent as baggage rather than in a header of its own, because a server from before there were levels accepts baggage
   * from an Admin UI on another origin, and would make the browser refuse to send a header it doesn't know.
   */
  private fun levelOf(request: ContainerRequestContext): Int? =
    request.getHeaderString("baggage")?.split(",")
      ?.map { it.trim().split("=", limit = 2) }
      ?.firstOrNull { it.size == 2 && it[0].trim().equals(LEVEL_BAGGAGE_KEY, ignoreCase = true) }
      ?.get(1)?.trim()?.toIntOrNull()

  companion object {
    /** The lowest `adminUiLevel` (admin-frontend/open_admin_app/lib/api/admin_ui_level.dart) this server works with. */
    const val MINIMUM_LEVEL = 1

    // CorsFilter exposes this one to an Admin UI on another origin
    const val MINIMUM_LEVEL_HEADER = "X-FH-Admin-UI-Minimum"
    const val LEVEL_BAGGAGE_KEY = "x-fh-admin-ui"

    private val READ_METHODS = setOf("GET", "HEAD", "OPTIONS")
  }
}
