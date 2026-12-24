package io.featurehub.mr.mcp

import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotAuthorizedException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import org.slf4j.LoggerFactory

/** what the admin API's refusals mean to a model, as tool errors it can explain to the person */
object McpToolErrors {
  private val log = LoggerFactory.getLogger(McpToolErrors::class.java)

  fun from(e: Exception, tool: String): McpToolResult = when (e) {
    is ForbiddenException, is NotAuthorizedException ->
      McpToolResult.error("you don't have permission to do this in FeatureHub", McpOutcome.DENIED)
    is NotFoundException -> McpToolResult.error("not found, or you can't see it", McpOutcome.NOT_FOUND)
    is WebApplicationException -> when (e.response.status) {
      409 -> McpToolResult.error("someone else changed this since it was read, or it is locked: read it again",
        McpOutcome.CONFLICT)
      412 -> McpToolResult.error("the same strategy is used more than once", McpOutcome.INVALID)
      422 -> McpToolResult.error("FeatureHub refused this: ${e.response.entity ?: e.message}", McpOutcome.INVALID)
      400 -> McpToolResult.error("FeatureHub refused this: ${e.message}", McpOutcome.INVALID)
      else -> {
        log.warn("mcp: {} failed with status {}", tool, e.response.status, e)
        McpToolResult.error("FeatureHub couldn't do this (status ${e.response.status})")
      }
    }
    else -> {
      log.error("mcp: {} failed", tool, e)
      McpToolResult.error("FeatureHub couldn't do this because of an error on the server")
    }
  }
}
