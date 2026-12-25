package io.featurehub.mr.mcp

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpSkill
import io.featurehub.db.api.McpScopes
import io.featurehub.metrics.MetricsCollector
import io.featurehub.mr.model.Person
import jakarta.ws.rs.core.SecurityContext
import java.util.UUID

/**
 * Who an MCP call is for, passed explicitly to the dispatcher and every tool: never held in a thread-local. Tools run
 * on the request's own thread and act through the admin API's resources with [securityContext], so every permission
 * check is the one the admin app gets.
 */
data class McpRequestContext(
  val organisationId: UUID,
  val person: Person,
  val sessionId: UUID,
  /** what the session may do now: [McpScopes.READ] or [McpScopes.FULL] */
  val scope: String,
  val client: McpClientInfo,
  val policy: McpPolicy,
  val securityContext: SecurityContext,
) {
  fun allows(toolScope: String): Boolean = toolScope in McpScopes.expand(scope)
}

/** a tool's answer: what the model sees, and how it went, for the metrics */
class McpToolResult(
  val structured: Any,
  val isError: Boolean = false,
  val outcome: McpOutcome = if (isError) McpOutcome.ERROR else McpOutcome.OK,
) {
  companion object {
    @JvmStatic
    fun ok(structured: Any) = McpToolResult(structured)

    @JvmStatic
    @JvmOverloads
    fun error(message: String, outcome: McpOutcome = McpOutcome.ERROR, extra: Map<String, Any?> = mapOf()) =
      McpToolResult(mapOf("error" to message) + extra, true, outcome)
  }
}

/** how a tool call ended. A fixed list, as it is a metric label */
enum class McpOutcome(val label: String) {
  OK("ok"),
  ERROR("error"),
  INVALID("invalid"),
  DENIED("denied"),
  NOT_FOUND("not_found"),
  CONFLICT("conflict"),
  OUT_OF_SCOPE("out_of_scope"),
}

/** a tool's arguments were wrong: reported to the model as a tool error it can correct */
class McpInvalidArgument(message: String) : RuntimeException(message)

/**
 * One MCP tool. Every tool declares the scope it needs; the registry refuses a tool without a known one, and the
 * dispatcher checks it before every call, whether or not the tool was listed.
 */
interface McpTool {
  /** a fixed name, also used as a metric label */
  val name: String
  val title: String
  val description: String
  val scope: String
  /** JSON Schema of the arguments */
  val inputSchema: Map<String, Any>
  /** true for a tool that changes nothing */
  val readOnly: Boolean
  /** the skill it belongs to, which the organisation may switch off; null for a tool always offered */
  val skill: McpSkill?
    get() = null

  fun call(context: McpRequestContext, arguments: JsonNode): McpToolResult
}

/** the tools this server offers: an explicit list, never derived from the API */
class McpToolRegistry(tools: List<McpTool>) {
  val tools: List<McpTool>
  private val byName: Map<String, McpTool>

  init {
    tools.forEach {
      require(McpScopes.isKnown(it.scope)) { "MCP tool ${it.name} must declare its scope (read or full)" }
      require(!it.readOnly || it.scope == McpScopes.READ) { "MCP tool ${it.name} changes nothing, so needs only read" }
      require(it.readOnly || it.scope == McpScopes.FULL) { "MCP tool ${it.name} changes something, so needs full" }
      require(toolName.matches(it.name)) { "MCP tool name ${it.name} isn't a valid tool name" }
    }
    require(tools.map { it.name }.toSet().size == tools.size) { "MCP tool names must be unique" }
    this.tools = tools
    byName = tools.associateBy { it.name }
  }

  fun find(name: String): McpTool? = byName[name]

  /** the tools a session with this scope may call, of the skills its organisation hasn't switched off */
  fun visibleTo(context: McpRequestContext): List<McpTool> =
    tools.filter { context.allows(it.scope) && context.policy.allowsSkill(it.skill) }

  companion object {
    private val toolName = Regex("^[a-z][a-z0-9_]{1,63}$")
  }
}

/**
 * MCP metrics. Every label comes from a fixed list: the tool name from the registry, the outcome from [McpOutcome],
 * and the client family from [clientFamily]. Nothing a client chooses (its name, its URLs) becomes a label, and there
 * is no organisation label.
 */
object McpMetrics {
  private val calls = MetricsCollector.labelledCounter("mcp_tool_calls",
    "MCP tool calls, by tool, outcome and the family of the client", "tool", "outcome", "client_family")
  private val messages = MetricsCollector.labelledCounter("mcp_messages",
    "MCP messages, by method", "method")

  private val knownMethods = setOf("initialize", "ping", "tools/list", "tools/call", "notifications/initialized")

  fun toolCall(tool: String, outcome: McpOutcome, client: McpClientInfo) {
    calls.labels(tool, outcome.label, clientFamily(client)).inc()
  }

  fun message(method: String) {
    messages.labels(if (method in knownMethods) method else "other").inc()
  }

  /**
   * A label for a client, from what was verified about it: a metadata URL or https redirect host on a known
   * assistant's domain. A client whose redirect could be received by any local program is `unverified`, whatever its
   * metadata says, as is one nothing was verified about.
   */
  fun clientFamily(client: McpClientInfo): String {
    val verified = client.clientIdentifier ?: return "unverified"
    if (!client.redirectVerified) return "unverified"

    val host = verified.removePrefix("https://").substringBefore('/').substringBefore(':').lowercase()
    fun on(domain: String) = host == domain || host.endsWith(".$domain")

    return when {
      on("claude.ai") || on("anthropic.com") -> "claude"
      on("chatgpt.com") || on("openai.com") -> "chatgpt"
      on("cursor.com") || on("cursor.sh") -> "cursor"
      on("vscode.dev") || on("visualstudio.com") -> "vscode"
      else -> "other_verified"
    }
  }
}

/** reads typed arguments from a tool call, as tool errors the model can correct */
class McpArguments(private val node: JsonNode) {
  fun string(name: String): String =
    optionalString(name) ?: throw McpInvalidArgument("`$name` is required")

  fun optionalString(name: String): String? {
    val value = node.get(name) ?: return null
    if (value.isNull) return null
    if (!value.isTextual) throw McpInvalidArgument("`$name` must be a string")
    return value.asText()
  }

  fun uuid(name: String): UUID {
    val text = string(name)
    return try {
      UUID.fromString(text)
    } catch (e: IllegalArgumentException) {
      throw McpInvalidArgument("`$name` must be an id (a UUID)")
    }
  }

  fun optionalUuid(name: String): UUID? = optionalString(name)?.let {
    try {
      UUID.fromString(it)
    } catch (e: IllegalArgumentException) {
      throw McpInvalidArgument("`$name` must be an id (a UUID)")
    }
  }

  fun optionalLong(name: String): Long? {
    val value = node.get(name) ?: return null
    if (value.isNull) return null
    if (!value.canConvertToLong() || !value.isIntegralNumber) throw McpInvalidArgument("`$name` must be a whole number")
    return value.asLong()
  }

  fun long(name: String): Long = optionalLong(name) ?: throw McpInvalidArgument("`$name` is required")

  fun optionalInt(name: String, min: Int, max: Int): Int? {
    val value = optionalLong(name) ?: return null
    if (value < min || value > max) throw McpInvalidArgument("`$name` must be from $min to $max")
    return value.toInt()
  }

  fun optionalBoolean(name: String): Boolean? {
    val value = node.get(name) ?: return null
    if (value.isNull) return null
    if (!value.isBoolean) throw McpInvalidArgument("`$name` must be true or false")
    return value.asBoolean()
  }

  fun has(name: String): Boolean = node.has(name)

  fun raw(name: String): JsonNode? = node.get(name)
}
