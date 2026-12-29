package io.featurehub.mr.scim

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.node.ObjectNode
import com.unboundid.scim2.common.exceptions.BadRequestException
import com.unboundid.scim2.common.exceptions.ScimException
import com.unboundid.scim2.common.utils.JsonUtils
import jakarta.ws.rs.core.Response
import java.io.InputStream
import java.util.UUID

/** what the SCIM resources share: reading bodies, and writing SCIM JSON */
internal object ScimSupport {
  const val MAX_BODY_BYTES = ScimResource.MAX_BODY_BYTES

  fun notFound(): Response = ScimErrors.response(404, "no such resource")

  fun uuid(id: String): UUID? = try {
    UUID.fromString(id)
  } catch (e: IllegalArgumentException) {
    null
  }

  /** the body, at most [maxBytes], as a JSON object */
  fun read(body: InputStream?, maxBytes: Int = MAX_BODY_BYTES): ObjectNode {
    val bytes = body?.readNBytes(maxBytes + 1) ?: ByteArray(0)
    if (bytes.size > maxBytes) {
      throw ScimException(413, null, "the request may be at most $maxBytes bytes")
    }
    val node = try {
      // one JSON value only: a second one after it would otherwise be dropped unread
      JsonUtils.getObjectReader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(bytes)
    } catch (e: Exception) {
      null
    }
    return node as? ObjectNode ?: throw BadRequestException.invalidSyntax("the request must be a JSON object")
  }

  fun json(value: Any): String = JsonUtils.getObjectWriter().writeValueAsString(value)

  fun ok(value: Any): Response = Response.ok(json(value)).type(SCIM_JSON).build()
}
