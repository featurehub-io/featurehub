package io.featurehub.edge.rest

import io.featurehub.sse.model.FeatureStateUpdate
import jakarta.ws.rs.BadRequestException
import java.util.*

/**
 * Checks the parts of a test SDK (PUT) request that the client supplies, so a malformed one is a 400 and not a
 * 500 from an exception thrown while parsing it. Shared by every Edge resource that accepts these requests.
 */
object FeatureUpdateRequest {
  /**
   * An environment id from the path, or a 400 when it isn't a UUID.
   */
  fun environmentId(id: String?): UUID {
    if (id == null) throw BadRequestException("no environment id")

    return try {
      UUID.fromString(id)
    } catch (e: IllegalArgumentException) {
      throw BadRequestException("environment id is not a UUID")
    }
  }

  /**
   * An encoded SDK url ("environmentId/apiKey", with "/" sent as "+") split into its environment id and API key,
   * or a 400 when it isn't one.
   */
  fun sdkUrl(sdkUrl: String?): Pair<UUID, String> {
    val parts = (sdkUrl ?: "").replace("+", "/").split("/")
    if (parts.size != 2 || parts[1].isEmpty()) {
      throw BadRequestException("sdk url must be environmentId/apiKey")
    }

    return Pair(environmentId(parts[0]), parts[1])
  }

  /**
   * The update in the request's body, or a 400 when there isn't one.
   */
  fun body(featureStateUpdate: FeatureStateUpdate?): FeatureStateUpdate {
    return featureStateUpdate ?: throw BadRequestException("no feature update in the request")
  }
}
