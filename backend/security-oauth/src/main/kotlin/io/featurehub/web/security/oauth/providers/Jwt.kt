package io.featurehub.web.security.oauth.providers

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import java.util.*

object Jwt {
  private val log = LoggerFactory.getLogger(Jwt::class.java)
  private val mapper = ObjectMapper()
  /**
   * The claims in a JWT, or null (logged) when there is no token or it isn't a JWT. The token itself is never logged,
   * as it would let anyone who reads the log act as the person.
   */
  fun decodeJwt(jwt: String?): Map<String, Any?>? {
    if (jwt.isNullOrBlank()) {
      log.error("OAuth2: the provider sent no token to read the person's details from (an ID token needs the " +
        "openid scope)")
      return null
    }
    val parts = jwt.split("\\.".toRegex()).toTypedArray()
    if (parts.size != 3) {
      log.error("OAuth2: the provider's token isn't a JWT (it has {} parts, not 3), so the person's details can't " +
        "be read from it", parts.size)
      return null
    }
    return try {
      val body = String(Base64.getUrlDecoder().decode(parts[1].trimEnd('=')))
      mapper.readValue(body, object : TypeReference<Map<String, Any?>?>() {})
    } catch (e: JsonProcessingException) {
      log.error("OAuth2: couldn't read the claims in the provider's token: {}", e.originalMessage)
      null
    } catch (e: IllegalArgumentException) {
      log.error("OAuth2: the provider's token isn't a JWT: {}", e.message)
      null
    }
  }
}
