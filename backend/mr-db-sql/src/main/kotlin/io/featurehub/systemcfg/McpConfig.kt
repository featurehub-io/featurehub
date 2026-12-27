package io.featurehub.systemcfg

import com.fasterxml.jackson.core.type.TypeReference
import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpClientPolicy
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.McpSkill
import io.featurehub.db.services.SystemConfigChange
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.model.UpdatedSystemConfig
import jakarta.inject.Inject
import org.glassfish.hk2.api.IterableProvider
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.net.URI
import java.time.Duration
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * An organisation's settings for AI assistants connecting through MCP. Only superusers change System Config. Nobody
 * may connect until `mcp.access` is set, and MCP may not change values in production environments until
 * `mcp.production-writes` allows it. Creating a feature isn't covered: a new boolean feature starts false and locked
 * in every environment, production included, as it does through the admin API. The check uses the environment as
 * read at the start of a call, so one marked production while a change is saved isn't caught: an accepted gap, as
 * permissions by environment label will replace it.
 */
class McpConfig @Inject constructor(
  // none where MCP isn't served
  private val sessionApis: IterableProvider<McpSessionApi>
) : KnownSystemConfigSource {
  override fun presaveUpdateCheck(changes: List<UpdatedSystemConfig>, orgId: UUID): String? {
    for (change in changes) {
      val value = change.value
      val problem = when (change.key) {
        cfg_access -> enumProblem(cfg_access, value, McpAccessMode.entries)
        cfg_client_policy -> enumProblem(cfg_client_policy, value, McpClientPolicy.entries)
        cfg_production_writes -> enumProblem(cfg_production_writes, value, McpProductionWrites.entries)
        cfg_max_session_ttl -> durationProblem(cfg_max_session_ttl, value, Duration.ofMinutes(5),
          McpPolicy.LONGEST_SESSION_TTL)
        cfg_access_token_ttl -> durationProblem(cfg_access_token_ttl, value, McpPolicy.SHORTEST_ACCESS_TOKEN_TTL,
          McpPolicy.LONGEST_ACCESS_TOKEN_TTL)
        cfg_allowed_clients -> allowedClientsProblem(value)
        cfg_allow_local_assistants -> if (value == null || value is Boolean) null
          else "$cfg_allow_local_assistants must be true or false"
        cfg_trusted_app_schemes -> trustedAppSchemesProblem(value)
        else -> if (change.key in skillKeys && value != null && value !is Boolean) "${change.key} must be true or false"
          else null
      }
      if (problem != null) return problem
    }

    return null
  }

  override fun configUpdateCheck(changes: Map<String, SystemConfigChange>, orgId: UUID) {
    if (changes.keys.none { it.startsWith(prefix) }) return

    sessionApis.forEach { api ->
      api.forgetPolicy()
      // a lower limit applies to sessions already running; a higher one only to new ones
      if (changes.containsKey(cfg_max_session_ttl)) {
        api.applyMaxSessionTtl(orgId, api.policy(orgId).maxSessionTtl)
      }
    }
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(McpConfig::class.java)

    const val prefix = "mcp."
    const val cfg_access = "mcp.access"
    const val cfg_max_session_ttl = "mcp.session.max-ttl"
    const val cfg_access_token_ttl = "mcp.access-token.ttl"
    const val cfg_client_policy = "mcp.client-policy"
    const val cfg_allowed_clients = "mcp.allowed-clients"
    const val cfg_production_writes = "mcp.production-writes"
    const val cfg_allow_local_assistants = "mcp.allow-local-assistants"
    const val cfg_trusted_app_schemes = "mcp.trusted-app-schemes"
    const val skillPrefix = "mcp.skills."

    /** a skill's System Config key: on unless it is stored as false */
    @JvmStatic
    fun skillKey(skill: McpSkill) = skillPrefix + skill.key

    private val skillKeys = McpSkill.entries.map { skillKey(it) }.toSet()

    /** what each skill lets an AI assistant do, for System Config's list of settings */
    private fun skillDescription(skill: McpSkill): String = when (skill) {
      McpSkill.FEATURE_VALUES ->
        "Whether AI assistants may set a feature's value in an environment (their tool is set_feature_value). " +
          "Locked values can't be changed. On unless switched off."
      McpSkill.STRATEGY_VALUES ->
        "Whether AI assistants may set the value a strategy serves on a feature value (its tool is " +
          "set_strategy_value). Only strategies already attached to the value: its own, and the application and " +
          "portfolio strategies linked to it. Nothing else changes: not which strategies there are, their order, " +
          "rules or percentage, nor the value's default, lock or retired flag. On unless switched off."
      McpSkill.RETIRE_FEATURES ->
        "Whether AI assistants may retire a feature in an environment, or bring it back (their tool is " +
          "retire_feature). On unless switched off."
      McpSkill.CREATE_FEATURES ->
        "Whether AI assistants may create features (their tool is create_feature). A new feature gets its starting " +
          "value in every environment, production included. On unless switched off."
      McpSkill.FEATURE_DETAILS ->
        "Whether AI assistants may change a feature's name and description (their tool is update_feature_details), " +
          "but not its key or type. On unless switched off."
    }

    private val stringListRef = object : TypeReference<List<String>>() {}

    private fun <T : Enum<T>> enumProblem(key: String, value: Any?, values: List<T>): String? {
      if (value == null) return null
      return if (value is String && values.any { it.name == value }) null
        else "$key must be one of ${values.joinToString(", ") { it.name }}"
    }

    private fun durationProblem(key: String, value: Any?, shortest: Duration, longest: Duration): String? {
      if (value == null) return null
      val duration = (value as? String)?.let { parseDuration(it) }
        ?: return "$key must be an ISO-8601 duration, such as P1D or PT30M"
      if (duration < shortest || duration > longest) {
        return "$key must be from $shortest to $longest"
      }
      return null
    }

    fun parseDuration(value: String): Duration? = try {
      Duration.parse(value.trim())
    } catch (e: DateTimeParseException) {
      null
    }

    /**
     * An allowed client is something a client can't choose for itself: the https URL of its metadata document
     * (matched exactly), or an https redirect host, with a port only if it isn't 443. Never a client's name.
     */
    fun allowedClientProblem(entry: String): String? {
      if (entry.startsWith("https://")) {
        val uri = try {
          URI(entry)
        } catch (e: Exception) {
          return "`$entry` is not a URL"
        }
        if (uri.host.isNullOrEmpty() || uri.userInfo != null || uri.fragment != null) {
          return "`$entry` must be an https URL with a host and no user or fragment"
        }
        if (uri.path.isNullOrEmpty() || uri.path == "/") {
          return "`$entry` must be a client metadata document URL, with a path; for a redirect host give the host alone"
        }
        return null
      }

      if (entry.contains("://")) {
        return "`$entry` must be an https metadata URL or a host name"
      }

      return if (hostPattern.matches(entry)) null
        else "`$entry` must be a host name such as claude.ai (with :port only if it isn't 443), no wildcards"
    }

    private val hostPattern =
      Regex("^(?=.{1,253}(:\\d{1,5})?$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+(:\\d{1,5})?$")

    private fun allowedClientsProblem(value: Any?): String? {
      if (value == null) return null
      if (value !is List<*> || value.any { it !is String }) return "$cfg_allowed_clients must be a list"
      for (entry in value) {
        allowedClientProblem(entry as String)?.let { return "$cfg_allowed_clients: $it" }
      }
      return null
    }

    /**
     * At most 64 characters, so a redirect's scheme always survives being stored with a sign-in or session (as far as
     * its host, in 255 characters) and is still found when it's read back
     */
    private val appSchemePattern = Regex("^[a-z][a-z0-9+.-]{0,63}$")

    /**
     * A trusted app-link scheme is the scheme alone, lowercase and without its colon (`cursor`), as a redirect's scheme
     * is compared lowercased. Never http or https, which aren't app links, nor a scheme no redirect may use.
     */
    fun trustedAppSchemeProblem(entry: String): String? = when {
      entry == "http" || entry == "https" ->
        "`$entry` isn't an app's link: https sites are listed in $cfg_allowed_clients"
      !appSchemePattern.matches(entry) ->
        "`$entry` must be a scheme alone, in lowercase and without its colon, such as cursor, of at most 64 characters"
      entry in McpClientInfo.REFUSED_SCHEMES -> "`$entry:` can never be an app's link"
      else -> null
    }

    private fun trustedAppSchemesProblem(value: Any?): String? {
      if (value == null) return null
      if (value !is List<*> || value.any { it !is String }) return "$cfg_trusted_app_schemes must be a list"
      for (entry in value) {
        trustedAppSchemeProblem(entry as String)?.let { return "$cfg_trusted_app_schemes: $it" }
      }
      return null
    }

    /**
     * The policy from the stored (JSON) values, keyed by setting. Anything that can't be read falls back to the
     * safest value: no access, the default lifetimes, the allowlist with nothing on it, and no production writes.
     */
    @JvmStatic
    fun policyFrom(stored: Map<String, String?>): McpPolicy {
      fun text(key: String): String? = stored[key]?.let {
        try {
          // a stored JSON null can't be read either: only a setting that isn't stored at all takes its default
          CacheJsonMapper.mapper.readValue(it, String::class.java)
            ?: throw IllegalArgumentException("it is null")
        } catch (e: Exception) {
          log.warn("mcp: the stored {} can't be read, so its safest value applies: {}", key, e.message)
          ""
        }
      }

      fun <T : Enum<T>> enum(key: String, values: List<T>, default: T, unreadable: T): T {
        val value = text(key) ?: return default
        return values.firstOrNull { it.name == value } ?: unreadable
      }

      fun duration(key: String, default: Duration, longest: Duration): Duration {
        val value = text(key) ?: return default
        return parseDuration(value)?.takeIf { !it.isNegative && !it.isZero }?.coerceAtMost(longest) ?: default
      }

      // anything but a stored true is the safer false
      fun flag(key: String): Boolean = stored[key]?.let {
        try {
          CacheJsonMapper.mapper.readTree(it).let { node -> node.isBoolean && node.booleanValue() }
        } catch (e: Exception) {
          log.warn("mcp: the stored {} can't be read, so it is off: {}", key, e.message)
          false
        }
      } ?: false

      val allowed = stored[cfg_allowed_clients]?.let {
        try {
          CacheJsonMapper.mapper.readValue(it, stringListRef).filter { entry -> allowedClientProblem(entry) == null }
        } catch (e: Exception) {
          log.warn("mcp: the stored {} can't be read, so no client is allowed by it: {}", cfg_allowed_clients, e.message)
          listOf()
        }
      } ?: listOf()

      val trustedSchemes = stored[cfg_trusted_app_schemes]?.let {
        try {
          CacheJsonMapper.mapper.readValue(it, stringListRef).filter { entry -> trustedAppSchemeProblem(entry) == null }
        } catch (e: Exception) {
          log.warn("mcp: the stored {} can't be read, so no app's link is trusted: {}", cfg_trusted_app_schemes, e.message)
          listOf()
        }
      } ?: listOf()

      // a skill is on unless stored as false: one that can't be read is off, the safer choice
      val disabledSkills = McpSkill.entries.filter { skill ->
        stored[skillKey(skill)]?.let {
          try {
            CacheJsonMapper.mapper.readTree(it).let { node -> !(node.isBoolean && node.booleanValue()) }
          } catch (e: Exception) {
            log.warn("mcp: the stored {} can't be read, so it is off: {}", skillKey(skill), e.message)
            true
          }
        } ?: false
      }.toSet()

      return McpPolicy(
        access = enum(cfg_access, McpAccessMode.entries, McpAccessMode.NONE, McpAccessMode.NONE),
        maxSessionTtl = duration(cfg_max_session_ttl, McpPolicy.DEFAULT_MAX_SESSION_TTL, McpPolicy.LONGEST_SESSION_TTL),
        accessTokenTtl = duration(cfg_access_token_ttl, McpPolicy.DEFAULT_ACCESS_TOKEN_TTL,
          McpPolicy.LONGEST_ACCESS_TOKEN_TTL),
        clientPolicy = enum(cfg_client_policy, McpClientPolicy.entries, McpClientPolicy.ANY, McpClientPolicy.ALLOWLIST),
        allowedClients = allowed.toSet(),
        productionWrites = enum(cfg_production_writes, McpProductionWrites.entries, McpProductionWrites.DENY,
          McpProductionWrites.DENY),
        allowLocalAssistants = flag(cfg_allow_local_assistants),
        trustedAppSchemes = trustedSchemes.toSet(),
        disabledSkills = disabledSkills,
      )
    }

    private val stringRef = KnownSystemConfigSource.stringRef

    val config = listOf(
      ValidSystemConfig(cfg_access,
        "Who may connect an AI assistant (such as Claude or ChatGPT) to FeatureHub through MCP: NONE, EVERYONE, or " +
          "GROUPS (members of the groups chosen in the MCP access settings). Someone in no group can never connect.",
        false, stringRef, true, McpAccessMode.NONE.name),
      ValidSystemConfig(cfg_max_session_ttl,
        "How long an AI assistant stays connected before the person must log in again, as an ISO-8601 duration. " +
          "At most P30D. Lowering it shortens connections already made.",
        false, stringRef, true, "P1D"),
      ValidSystemConfig(cfg_access_token_ttl,
        "How long each MCP access token lasts before the assistant refreshes it, from PT5M to PT24H.",
        false, stringRef, true, "PT30M"),
      ValidSystemConfig(cfg_client_policy,
        "ANY: any AI assistant may be connected. ALLOWLIST: only those in mcp.allowed-clients.",
        false, stringRef, true, McpClientPolicy.ANY.name),
      ValidSystemConfig(cfg_allowed_clients,
        "With mcp.client-policy ALLOWLIST, the assistants that may connect: the https URL of a client's metadata " +
          "document, or an https redirect host such as claude.ai. Client names aren't accepted, as anyone can choose one.",
        false, stringListRef, true, listOf<String>()),
      ValidSystemConfig(cfg_allow_local_assistants,
        "With mcp.client-policy ALLOWLIST, whether assistants running on the person's own computer that receive access " +
          "at localhost or a loopback address (such as desktop and editor assistants) may also connect. FeatureHub " +
          "can't verify which program these are, so they can't be put on the allowlist one by one. It doesn't cover " +
          "app links: see mcp.trusted-app-schemes.",
        false, KnownSystemConfigSource.boolRef, true, false),
      ValidSystemConfig(cfg_trusted_app_schemes,
        "With mcp.client-policy ALLOWLIST, the app-link schemes whose links may receive access, such as cursor (the " +
          "scheme alone, in lowercase and without its colon). FeatureHub can't confirm which app opens a link, and a " +
          "browser's own schemes (such as x-safari-https or googlechromes) pass access on to a website, so only list " +
          "the schemes of apps you trust. An app's link whose scheme isn't listed can't connect.",
        false, stringListRef, true, listOf<String>()),
      ValidSystemConfig(cfg_production_writes,
        "What an AI assistant may change in an environment marked production: DENY (the default), CONFIRM (ask the " +
          "person each time; assistants that can't ask are denied) or ALLOW.",
        false, stringRef, true, McpProductionWrites.DENY.name),
    ) + McpSkill.entries.map { skill ->
      ValidSystemConfig(skillKey(skill), skillDescription(skill), false, KnownSystemConfigSource.boolRef, true, true)
    }
  }

  override val name: String
    get() = "mcp"
  override val knownConfig: List<ValidSystemConfig>
    get() = config
  override val readOnlyConfg: List<ReadOnlySystemConfig>
    get() = listOf()
}
