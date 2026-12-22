package io.featurehub.mr.auth

import io.featurehub.mr.model.CreatedPersonalAccessToken
import io.featurehub.mr.model.CreatedScimToken
import jakarta.annotation.Priority
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerResponseContext
import jakarta.ws.rs.container.ContainerResponseFilter
import jakarta.ws.rs.ext.Provider

/**
 * A response that carries a token's value must never be cached, by the browser or anything in between, whatever the
 * request's method.
 */
@Provider
@Priority(90)
class TokenValueNoStoreFilter : ContainerResponseFilter {
  override fun filter(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext) {
    if (responseContext.entity is CreatedPersonalAccessToken || responseContext.entity is CreatedScimToken) {
      responseContext.headers.putSingle("Cache-Control", "no-store")
    }
  }
}
