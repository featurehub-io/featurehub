package io.featurehub.mr.mcp

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import io.featurehub.jersey.config.CacheJsonMapper
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Answers MCP's JSON-RPC messages, one per request, statelessly: nothing is kept between requests, so any server can
 * answer any message. `initialize` is answered but creates nothing; there is no MCP session id.
 */
class McpDispatcher(private val registry: McpToolRegistry, private val serverVersion: String) {
  sealed class Outcome {
    /** a response to send back */
    class Reply(val body: JsonNode, val httpStatus: Int = 200) : Outcome()

    /** a notification or a response from the client: accepted, with nothing to send back */
    object Accepted : Outcome()
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(McpDispatcher::class.java)
    private val json = JsonNodeFactory.instance
    private val mapper = CacheJsonMapper.mapper

    /** newest first: the first is offered to a client asking for one we don't know */
    val supportedVersions = listOf("2025-11-25", "2025-06-18", "2025-03-26")

    const val PARSE_ERROR = -32700
    const val INVALID_REQUEST = -32600
    const val METHOD_NOT_FOUND = -32601
    const val INVALID_PARAMS = -32602
    const val INTERNAL_ERROR = -32603

    /** the session's scope doesn't allow the tool it named */
    const val OUT_OF_SCOPE = -32001

    fun error(id: JsonNode?, code: Int, message: String, data: Any? = null): ObjectNode {
      val error = json.objectNode().put("code", code).put("message", message)
      if (data != null) error.set<JsonNode>("data", mapper.valueToTree(data))
      return json.objectNode().put("jsonrpc", "2.0").also {
        it.set<JsonNode>("id", id ?: json.nullNode())
        it.set<JsonNode>("error", error)
      }
    }

    private fun result(id: JsonNode, result: JsonNode): ObjectNode =
      json.objectNode().put("jsonrpc", "2.0").also {
        it.set<JsonNode>("id", id)
        it.set<JsonNode>("result", result)
      }
  }

  private val strictReader = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)

  fun dispatch(body: String, context: McpRequestContext): Outcome {
    val message = try {
      // one message per request: anything after it makes the body not JSON-RPC, rather than being ignored
      strictReader.readTree(body)
    } catch (e: Exception) {
      return Outcome.Reply(error(null, PARSE_ERROR, "the body isn't JSON"), 400)
    }

    if (message == null || !message.isObject) {
      // batches were removed from MCP in 2025-06-18
      return Outcome.Reply(error(null, INVALID_REQUEST, "send one JSON-RPC message per request"), 400)
    }

    val id = message.get("id")
    val method = message.get("method")

    if (method == null) {
      // a response to something we asked: we never ask, so there is nothing to do with it
      return if (message.has("result") || message.has("error")) Outcome.Accepted
        else Outcome.Reply(error(id, INVALID_REQUEST, "a request needs a method"), 400)
    }

    if (!method.isTextual || message.get("jsonrpc")?.asText() != "2.0") {
      return Outcome.Reply(error(id, INVALID_REQUEST, "not a JSON-RPC 2.0 request"), 400)
    }

    McpMetrics.message(method.asText())

    if (id == null) {
      // a notification (a message with no id at all): nothing to answer
      return Outcome.Accepted
    }

    if (id.isNull) {
      // a request's id must not be null (MCP): answered rather than dropped as if it were a notification
      return Outcome.Reply(error(null, INVALID_REQUEST, "id must be a string or a number, not null"), 400)
    }

    if (!id.isTextual && !id.isIntegralNumber) {
      return Outcome.Reply(error(null, INVALID_REQUEST, "id must be a string or a number"), 400)
    }

    val params = message.get("params") ?: json.objectNode()

    return Outcome.Reply(when (method.asText()) {
      "initialize" -> result(id, initialize(params))
      "ping" -> result(id, json.objectNode())
      "tools/list" -> result(id, listTools(context))
      "tools/call" -> callTool(id, params, context)
      else -> error(id, METHOD_NOT_FOUND, "this server has no method ${method.asText().take(100)}")
    })
  }

  private fun initialize(params: JsonNode): JsonNode {
    val asked = params.get("protocolVersion")?.asText()
    val version = if (asked in supportedVersions) asked else supportedVersions.first()

    return json.objectNode().also {
      it.put("protocolVersion", version)
      it.set<JsonNode>("capabilities", json.objectNode().set("tools", json.objectNode().put("listChanged", false)))
      it.set<JsonNode>("serverInfo", json.objectNode()
        .put("name", "featurehub")
        .put("title", "FeatureHub")
        .put("version", serverVersion))
      it.put("instructions",
        "FeatureHub holds feature flags and their values per environment. Find things with list_portfolios, " +
          "list_applications, list_environments and list_features. Read a value with get_feature_value before " +
          "changing it, and pass the version you read to the tool that changes it: a change based on an older version " +
          "is refused, so re-read and ask the person again. Locked values can't be changed here, and environments " +
          "marked production may be off limits.")
    }
  }

  private fun listTools(context: McpRequestContext): JsonNode {
    val tools = json.arrayNode()
    registry.visibleTo(context).forEach { tool ->
      tools.add(json.objectNode().also {
        it.put("name", tool.name)
        it.put("title", tool.title)
        it.put("description", tool.description)
        it.set<JsonNode>("inputSchema", mapper.valueToTree(tool.inputSchema))
        it.set<JsonNode>("annotations", json.objectNode()
          .put("title", tool.title)
          .put("readOnlyHint", tool.readOnly)
          .put("destructiveHint", false)
          .put("idempotentHint", tool.readOnly)
          .put("openWorldHint", false))
      })
    }
    return json.objectNode().set("tools", tools)
  }

  private fun callTool(id: JsonNode, params: JsonNode, context: McpRequestContext): JsonNode {
    val name = params.get("name")?.takeIf { it.isTextual }?.asText()
      ?: return error(id, INVALID_PARAMS, "tools/call needs the name of a tool")

    val tool = registry.find(name) ?: return error(id, INVALID_PARAMS, "there is no tool ${name.take(100)}")

    // the check that matters: hiding a tool from the list isn't enough, calling it by name must fail too
    if (!context.allows(tool.scope)) {
      McpMetrics.toolCall(tool.name, McpOutcome.OUT_OF_SCOPE, context.client)
      return error(id, OUT_OF_SCOPE,
        "this connection is read only, so it can't use ${tool.name}: connect again with full access if your " +
          "organisation allows it", mapOf("requiredScope" to tool.scope))
    }

    // as for scope: a switched-off skill's tool isn't listed, and calling it by name is refused too
    if (!context.policy.allowsSkill(tool.skill)) {
      McpMetrics.toolCall(tool.name, McpOutcome.OUT_OF_SCOPE, context.client)
      return error(id, OUT_OF_SCOPE,
        "your organisation has switched off what ${tool.name} does for AI assistants: make the change in FeatureHub " +
          "instead", mapOf("skill" to tool.skill!!.key))
    }

    val given = params.get("arguments")
    if (given != null && !given.isNull && !given.isObject) {
      return error(id, INVALID_PARAMS, "a tool's arguments must be an object of named values")
    }
    val arguments = given?.takeIf { it.isObject } ?: json.objectNode()

    val outcome = try {
      tool.call(context, arguments)
    } catch (e: McpInvalidArgument) {
      McpToolResult.error(e.message ?: "invalid arguments", McpOutcome.INVALID)
    } catch (e: Exception) {
      McpToolErrors.from(e, tool.name)
    }

    McpMetrics.toolCall(tool.name, outcome.outcome, context.client)

    val structured: JsonNode = mapper.valueToTree(outcome.structured)
    return result(id, json.objectNode().also {
      it.set<JsonNode>("content", json.arrayNode().add(
        json.objectNode().put("type", "text").put("text", mapper.writeValueAsString(structured))))
      // structuredContent must be an object
      it.set<JsonNode>("structuredContent", if (structured.isObject) structured else json.objectNode().set("result", structured))
      it.put("isError", outcome.isError)
    })
  }
}
