package io.featurehub.mr.scim

import com.unboundid.scim2.common.exceptions.ScimException
import com.unboundid.scim2.common.messages.ErrorResponse
import com.unboundid.scim2.common.utils.JsonUtils
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response

/** SCIM's media type, which every SCIM response uses */
const val SCIM_JSON = "application/scim+json"

/** SCIM error responses (RFC 7644 3.12), so an identity provider shows the reason */
object ScimErrors {
  @JvmStatic
  @JvmOverloads
  fun response(status: Int, detail: String, scimType: String? = null, retryAfterSeconds: Long? = null): Response {
    val error = ErrorResponse(status)
    error.detail = detail
    error.scimType = scimType
    return respond(error, retryAfterSeconds)
  }

  @JvmStatic
  fun response(e: ScimException): Response = respond(e.scimError, null)

  private fun respond(error: ErrorResponse, retryAfterSeconds: Long?): Response {
    val builder = Response.status(error.status).type(SCIM_JSON)
      .entity(JsonUtils.getObjectWriter().writeValueAsString(error))
    retryAfterSeconds?.let { builder.header(HttpHeaders.RETRY_AFTER, it) }
    // how to authenticate, as RFC 6750 asks of a 401
    if (error.status == 401) builder.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"scim\"")
    return builder.build()
  }
}
