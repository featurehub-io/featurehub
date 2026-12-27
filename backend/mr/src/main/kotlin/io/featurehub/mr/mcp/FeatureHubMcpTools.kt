package io.featurehub.mr.mcp

import jakarta.ws.rs.WebApplicationException
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSkill
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.api.ApplicationServiceDelegate
import io.featurehub.mr.api.EnvironmentFeatureServiceDelegate
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.api.FeatureHistoryServiceDelegate
import io.featurehub.mr.api.FeatureServiceDelegate
import io.featurehub.mr.api.PortfolioServiceDelegate
import io.featurehub.mr.model.Application
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureHistoryOrder
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyInstance
import jakarta.inject.Inject
import jakarta.ws.rs.NotFoundException
import java.math.BigDecimal
import java.util.UUID

/**
 * The tools an AI assistant may use: an explicit list, task shaped, with trimmed output. Each one acts through the
 * admin API's own resources with the caller's security context, so it can do exactly what the person could do in the
 * admin app, and is recorded as them.
 *
 * Never here: deleting anything; people, groups and permissions; service accounts and SDK keys; system config;
 * webhooks; personal access tokens. No feature's metadata is returned. A feature marked secret gets no special handling:
 * `secret` is only an attribute kept in the database, and FeatureHub has no process for secrets, so its values are read
 * and changed like any other feature's.
 *
 * Writes don't undo other people's changes: every write takes the version the model read, and a write based on any
 * other version is refused with the current state, so the model reads again. The version is checked just before the
 * save, which doesn't refuse a stale request itself: a call that only retires a feature succeeds even if someone changes
 * the value between the check and the save, and their value is kept. This is accepted. No tool locks or unlocks a
 * value, and a locked value can't be changed.
 *
 * Whether AI assistants can make changes in an environment is its policy's choice ([canChange]). Where they can't, every
 * tool that changes something there refuses, whatever the person may do themselves, and any added later must too. The
 * policy never affects reading: an assistant reads whatever the person can. It is checked with the environment as read at
 * the start of the call: a policy changed while a call runs applies from the next one.
 *
 * Every tool that changes something belongs to a skill ([McpSkill]) that the organisation can switch off: the dispatcher
 * then neither lists it nor runs it. So each does one kind of thing: set_feature_value doesn't retire a feature, and
 * retire_feature doesn't change its value. Tools that only read belong to none. set_strategy_value changes only the
 * value one attached strategy serves, by sending the value as it was read with only that changed, so the admin API's
 * merge changes nothing else.
 */
class FeatureHubMcpTools @Inject constructor(
  private val portfolios: PortfolioServiceDelegate,
  private val applications: ApplicationServiceDelegate,
  private val environments: EnvironmentServiceDelegate,
  private val features: FeatureServiceDelegate,
  private val values: EnvironmentFeatureServiceDelegate,
  private val history: FeatureHistoryServiceDelegate,
) {
  companion object {
    const val MAX_LIST = 200
    const val DEFAULT_LIST = 50

    private val mapper = CacheJsonMapper.mapper

    // all of the text must be one JSON value: by default Jackson ignores what follows the first

    private val strictJson = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)

    private fun schema(properties: Map<String, Map<String, Any>>, required: List<String> = listOf()): Map<String, Any> =
      mapOf("type" to "object", "properties" to properties, "required" to required, "additionalProperties" to false)

    private fun id(description: String) = mapOf("type" to "string", "format" to "uuid", "description" to description)
    private fun text(description: String) = mapOf("type" to "string", "description" to description)
    private fun integer(description: String, min: Int, max: Int) =
      mapOf("type" to "integer", "minimum" to min, "maximum" to max, "description" to description)

    private val featureKey = text("the feature's key, as SDKs use it")

    /**
     * Whether AI assistants can make changes in an environment: its policy says, and they can where it has none.
     * They can't in one marked production whose policy isn't a production one: it was marked by an older server, or the
     * upgrade failed for its portfolio, and it is still to be given the original production policy.
     */
    fun canChange(e: Environment): Boolean =
      e.policy?.aiChanges != false && (e.production != true || e.policy?.legacyProduction == true)
  }

  private fun portfolioOut(p: Portfolio) = mapOf("id" to p.id, "name" to p.name, "description" to p.description)

  private fun applicationOut(a: Application) =
    mapOf("id" to a.id, "name" to a.name, "description" to a.description, "portfolioId" to a.portfolioId)

  private fun environmentOut(e: Environment) = mapOf("id" to e.id, "name" to e.name, "description" to e.description,
    "production" to (e.production == true), "policy" to e.policy?.name, "aiChanges" to canChange(e))

  private fun featureOut(f: Feature) = mapOf(
    "id" to f.id, "key" to f.key, "name" to f.name, "type" to f.valueType?.toString(), "description" to f.description,
    "link" to f.link, "version" to f.version, "archived" to (f.whenArchived != null),
  )

  private fun valueOf(fv: FeatureValue, type: FeatureValueType?): Any? = when (type) {
    FeatureValueType.BOOLEAN -> fv.valueBoolean
    FeatureValueType.NUMBER -> fv.valueNumber
    FeatureValueType.STRING -> fv.valueString
    FeatureValueType.JSON -> fv.valueJson
    null -> fv.valueBoolean ?: fv.valueNumber ?: fv.valueString ?: fv.valueJson
  }

  private fun strategyOut(s: RolloutStrategy) = mapOf(
    "id" to s.id,
    "name" to s.name,
    "percentage" to s.percentage?.let { it / 10000.0 },
    "value" to s.value,
    "disabled" to (s.disabled == true),
    "attributes" to (s.attributes ?: listOf()).map {
      mapOf("field" to it.fieldName, "conditional" to it.conditional?.toString(), "type" to it.type?.toString(),
        "values" to it.values)
    },
  )

  private fun sharedStrategyOut(s: RolloutStrategyInstance, from: String) = mapOf(
    "id" to s.strategyId,
    "name" to s.name,
    "from" to from,
    "value" to s.value,
    "disabled" to (s.disabled == true),
  )

  private fun featureValueOut(fv: FeatureValue, feature: Feature?) : Map<String, Any?> {
    return mapOf(
      "environmentId" to fv.environmentId,
      "key" to fv.key,
      "type" to feature?.valueType?.toString(),
      "value" to valueOf(fv, feature?.valueType),
      "locked" to (fv.locked == true),
      "retired" to (fv.retired == true),
      "version" to fv.version,
      "whenUpdated" to fv.whenUpdated?.toString(),
      "whoUpdated" to fv.whoUpdated?.name,
      "strategies" to (fv.rolloutStrategies ?: listOf()).map { strategyOut(it) },
      // the admin API returns the shared strategies a value uses as instances: the application's, then the portfolio's
      "sharedStrategies" to (fv.rolloutStrategyInstances ?: listOf()).map { sharedStrategyOut(it, "application") } +
        (fv.portfolioStrategyInstances ?: listOf()).map { sharedStrategyOut(it, "portfolio") },
    )
  }

  /** with its details, for its description: only what [environmentOut] picks is returned */
  private fun environment(context: McpRequestContext, id: UUID): Environment =
    environments.getEnvironment(id, EnvironmentServiceDelegate.GetEnvironmentHolder().apply { includeDetails = true },
      context.securityContext)

  /** the application's environments, with their details, for their descriptions: only what [environmentOut] picks is returned */
  private fun allEnvironments(context: McpRequestContext, applicationId: UUID): List<Environment> =
    environments.findEnvironments(applicationId,
      EnvironmentServiceDelegate.FindEnvironmentsHolder().apply { includeDetails = true }, context.securityContext)

  private fun feature(context: McpRequestContext, applicationId: UUID, key: String): Feature =
    features.getFeatureByKey(applicationId, key, FeatureServiceDelegate.GetFeatureByKeyHolder(), context.securityContext)

  /** the refusal when this environment's policy doesn't let AI assistants make changes, or null when it does */
  private fun changeRefusal(env: Environment): McpToolResult? = if (canChange(env)) null else
    McpToolResult.error("AI assistants can't make changes in ${env.name}, as its environment policy doesn't let them: " +
      "make the change in FeatureHub instead", McpOutcome.DENIED)

  private fun currentValue(context: McpRequestContext, environmentId: UUID, key: String): FeatureValue? = try {
    values.getFeatureForEnvironment(environmentId, key, context.securityContext)
  } catch (e: NotFoundException) {
    null
  }

  private abstract inner class Tool(
    override val name: String,
    override val title: String,
    override val description: String,
    override val scope: String,
    /** stated apart from [scope], so the registry's check that they agree compares two declarations, not one */
    override val readOnly: Boolean,
    override val inputSchema: Map<String, Any>,
    override val skill: McpSkill? = null,
  ) : McpTool {

    override fun call(context: McpRequestContext, arguments: JsonNode): McpToolResult {
      // the schema says no other arguments: refuse a misspelt one rather than doing less than was asked
      val known = (inputSchema["properties"] as? Map<*, *>)?.keys ?: setOf<Any>()
      val unknown = arguments.fieldNames().asSequence().filter { it !in known }.toList()
      if (unknown.isNotEmpty()) {
        throw McpInvalidArgument("$name doesn't take ${unknown.joinToString(", ") { "`$it`" }}: its arguments are " +
          known.joinToString(", ") { "`$it`" })
      }
      return run(context, McpArguments(arguments))
    }

    abstract fun run(context: McpRequestContext, args: McpArguments): McpToolResult
  }

  private fun limit(args: McpArguments) = args.optionalInt("limit", 1, MAX_LIST) ?: DEFAULT_LIST

  private fun <T> capped(items: List<T>, limit: Int, out: (T) -> Any): Map<String, Any> =
    mapOf("items" to items.take(limit).map(out), "total" to items.size, "truncated" to (items.size > limit))

  private val listPortfolios = object : Tool("list_portfolios", "List portfolios",
    "The portfolios you can see. A portfolio holds applications.", McpScopes.READ, readOnly = true,
    schema(mapOf("filter" to text("only names containing this"), "limit" to integer("most to return", 1, MAX_LIST)))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val holder = PortfolioServiceDelegate.FindPortfoliosHolder().apply { filter = args.optionalString("filter") }
      return McpToolResult.ok(capped(portfolios.findPortfolios(holder, context.securityContext), limit(args)) {
        portfolioOut(it)
      })
    }
  }

  private val listApplications = object : Tool("list_applications", "List applications",
    "The applications in a portfolio that you can see. An application holds features and environments.",
    McpScopes.READ, readOnly = true,
    schema(mapOf("portfolioId" to id("the portfolio"), "filter" to text("only names containing this"),
      "limit" to integer("most to return", 1, MAX_LIST)), listOf("portfolioId"))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val holder = ApplicationServiceDelegate.FindApplicationsHolder().apply { filter = args.optionalString("filter") }
      return McpToolResult.ok(capped(applications.findApplications(args.uuid("portfolioId"), holder,
        context.securityContext), limit(args)) { applicationOut(it) })
    }
  }

  private val listEnvironments = object : Tool("list_environments", "List environments",
    "The environments of an application, in order, with each one's policy. Where `aiChanges` is false, its policy " +
      "doesn't let AI assistants make changes there, though they can read.", McpScopes.READ, readOnly = true,
    schema(mapOf("applicationId" to id("the application")), listOf("applicationId"))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      return McpToolResult.ok(mapOf("items" to
        allEnvironments(context, args.uuid("applicationId")).map { environmentOut(it) }))
    }
  }

  private val myPermissions = object : Tool("get_my_permissions", "What can I do here?",
    "What you may do in an application and each of its environments, so you can say up front what isn't allowed. " +
      "This connection may also be limited to reading. Where an environment's `aiChanges` is false, its policy doesn't " +
      "let AI assistants make changes there, whatever your roles.",
    McpScopes.READ, readOnly = true,
    schema(mapOf("applicationId" to id("the application")), listOf("applicationId"))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val appId = args.uuid("applicationId")
      val perms = applications.applicationPermissions(appId, context.securityContext)
      val changeable = allEnvironments(context, appId).filter { canChange(it) }.map { it.id }.toSet()
      return McpToolResult.ok(mapOf(
        "applicationRoles" to (perms.applicationRoles ?: listOf()).map { it.toString() },
        "environments" to (perms.environments ?: listOf()).map {
          mapOf("id" to it.id, "name" to it.name, "roles" to (it.roles ?: listOf()).map { role -> role.toString() },
            "aiChanges" to (it.id in changeable))
        },
        "connection" to mapOf(
          "scope" to context.scope,
        ),
      ))
    }
  }

  private val listFeatures = object : Tool("list_features", "List features",
    "The features of an application: key, name, type and description, without values.", McpScopes.READ, readOnly = true,
    schema(mapOf("applicationId" to id("the application"), "filter" to text("only keys or names containing this"),
      "limit" to integer("most to return", 1, MAX_LIST)), listOf("applicationId"))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val filter = args.optionalString("filter")?.lowercase()
      val found = features.getAllFeaturesForApplication(args.uuid("applicationId"),
        FeatureServiceDelegate.GetAllFeaturesForApplicationHolder(), context.securityContext)
        .filter { filter == null || it.key.lowercase().contains(filter) || it.name.lowercase().contains(filter) }
        .sortedBy { it.key }
      return McpToolResult.ok(capped(found, limit(args)) { featureOut(it) })
    }
  }

  private val getFeature = object : Tool("get_feature", "Get a feature everywhere",
    "A feature and its value in every environment of its application that you can see. A feature marked secret is " +
      "returned like any other.", McpScopes.READ, readOnly = true,
    schema(mapOf("applicationId" to id("the application"), "key" to featureKey), listOf("applicationId", "key"))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val appId = args.uuid("applicationId")
      val key = args.string("key")
      val feature = feature(context, appId, key)
      val perEnvironment = features.getAllFeatureValuesByApplicationForKey(appId, key,
        FeatureServiceDelegate.GetAllFeatureValuesByApplicationForKeyHolder(), context.securityContext)
      return McpToolResult.ok(mapOf(
        "feature" to featureOut(feature),
        "environments" to perEnvironment.map { fe ->
          mapOf(
            // these environments come without their details, so no description: left out rather than given as null
            "environment" to fe.environment?.let { environmentOut(it) - "description" },
            "value" to fe.featureValue?.let { featureValueOut(it, feature) },
            "yourRoles" to (fe.roles ?: listOf()).map { it.toString() },
          )
        },
      ))
    }
  }

  private val getFeatureValue = object : Tool("get_feature_value", "Get a feature's value",
    "A feature's value in one environment, with its strategies and the version to pass when changing it. A feature " +
      "marked secret is returned like any other.",
    McpScopes.READ, readOnly = true,
    schema(mapOf("environmentId" to id("the environment"), "key" to featureKey), listOf("environmentId", "key"))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val envId = args.uuid("environmentId")
      val key = args.string("key")
      val env = environment(context, envId)
      val feature = feature(context, env.applicationId, key)
      val value = currentValue(context, envId, key)
        ?: return McpToolResult.ok(mapOf("environment" to environmentOut(env), "feature" to featureOut(feature),
          "value" to null, "note" to "no value has been set in this environment yet: pass version 0 to set one"))
      return McpToolResult.ok(mapOf("environment" to environmentOut(env), "feature" to featureOut(feature),
        "value" to featureValueOut(value, feature)))
    }
  }

  private val featureHistory = object : Tool("get_feature_history", "Get a feature's history",
    "Who changed a feature's value, when and to what, newest first.", McpScopes.READ, readOnly = true,
    schema(mapOf("applicationId" to id("the application"), "key" to featureKey,
      "environmentId" to id("only this environment"), "limit" to integer("most changes to return", 1, 100)),
      listOf("applicationId", "key"))) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val appId = args.uuid("applicationId")
      val key = args.string("key")
      // only to say the feature doesn't exist, rather than returning no history
      feature(context, appId, key)
      val holder = FeatureHistoryServiceDelegate.ListFeatureHistoryHolder().apply {
        featureKeys = listOf(key)
        environmentIds = args.optionalUuid("environmentId")?.let { listOf(it) }
        max = args.optionalInt("limit", 1, 100) ?: 20
        order = FeatureHistoryOrder.DESC
      }
      val found = history.listFeatureHistory(appId, holder, context.securityContext)
      return McpToolResult.ok(mapOf("items" to (found.items ?: listOf()).map { item ->
        mapOf("environmentId" to item.envId, "changes" to (item.history ?: listOf()).map {
          mapOf("version" to it.version, "when" to it.`when`?.toString(), "who" to it.who?.name,
            "value" to it.value,
            "locked" to it.locked, "retired" to it.retired,
            "strategies" to (it.rolloutStrategies ?: listOf()).map { s -> s.name })
        })
      }))
    }
  }

  /** whether `saved` holds the value `asked` for; numbers compare by value, so 1.0 is 1 */
  private fun sameValue(saved: FeatureValue, asked: FeatureValue, type: FeatureValueType): Boolean = when (type) {
    FeatureValueType.NUMBER -> saved.valueNumber == asked.valueNumber ||
      (saved.valueNumber != null && asked.valueNumber != null && saved.valueNumber!!.compareTo(asked.valueNumber) == 0)
    else -> valueOf(saved, type) == valueOf(asked, type)
  }

  /**
   * Sets the new value in the typed field and in `value`, which the MR reads first: a copy of what was read carries
   * the old one there.
   */
  private fun parseValue(type: FeatureValueType, raw: JsonNode, target: FeatureValue) {
    when (type) {
      FeatureValueType.BOOLEAN -> {
        if (!raw.isBoolean) throw McpInvalidArgument("this is a boolean feature: `value` must be true or false")
        target.valueBoolean = raw.asBoolean()
        target.value = target.valueBoolean
      }
      FeatureValueType.NUMBER -> {
        if (!raw.isNumber) throw McpInvalidArgument("this is a number feature: `value` must be a number")
        target.valueNumber = raw.decimalValue()
        target.value = target.valueNumber
      }
      FeatureValueType.STRING -> {
        if (!raw.isTextual && !raw.isNull) throw McpInvalidArgument("this is a string feature: `value` must be a string")
        target.valueString = if (raw.isNull) null else raw.asText()
        target.value = target.valueString
      }
      FeatureValueType.JSON -> {
        if (raw.isNull) {
          // no value, as a string feature's null is
          target.valueJson = null
          target.value = null
        } else {
          // a JSON feature holds JSON text: accept JSON itself, or a string of it, but only all of it being JSON
          val text = if (raw.isTextual) raw.asText() else mapper.writeValueAsString(raw)
          val parsed = try {
            strictJson.readTree(text)
          } catch (e: Exception) {
            null
          }
          if (parsed == null || parsed.isMissingNode) {
            throw McpInvalidArgument("this is a JSON feature: `value` must be JSON")
          }
          target.valueJson = text
          target.value = text
        }
      }
    }
  }

  /**
   * Changes one thing about a feature's value in an environment, with [change], from the version the model read. [lost]
   * says whether what was saved isn't what was asked for. Only what was asked for is checked: something else about the
   * value that someone changed in the meantime is kept, and isn't a conflict.
   */
  private fun changeValue(context: McpRequestContext, args: McpArguments, change: (FeatureValueType, FeatureValue) -> Unit,
                          lost: (FeatureValue, FeatureValue, FeatureValueType) -> Boolean): McpToolResult {
    val envId = args.uuid("environmentId")
    val key = args.string("key")
    val version = args.long("version")

    val env = environment(context, envId)
    changeRefusal(env)?.let { return it }
    val feature = feature(context, env.applicationId, key)
    val current = currentValue(context, envId, key)

    val currentVersion = current?.version ?: 0L
    if (currentVersion != version) {
      return McpToolResult.error("this value has changed since version $version: read it again and check with " +
        "the person before changing it", McpOutcome.CONFLICT,
        mapOf("current" to current?.let { featureValueOut(it, feature) }))
    }

    if (current?.locked == true) {
      return McpToolResult.error("this value is locked in ${env.name}: someone must unlock it in FeatureHub first",
        McpOutcome.DENIED)
    }

    // a copy of what was read, with only what the model asked for changed: the MR then changes only that, and
    // refuses if someone else changed it in the meantime
    val update = if (current == null) FeatureValue().key(key).environmentId(envId).locked(false)
      else mapper.convertValue(current, FeatureValue::class.java)
    change(feature.valueType!!, update)

    val saved = if (current == null) values.createFeatureForEnvironment(envId, key, update, context.securityContext)
      else values.updateFeatureForEnvironment(envId, key, update, context.securityContext)

    // the save merges from the version we read, so a change someone made since can win over ours without an error,
    // most simply when we ask for the value as it was: then what was saved isn't what was asked for
    if (lost(saved, update, feature.valueType!!)) {
      return McpToolResult.error("this value was changed by someone else while it was being saved, so it is not " +
        "what you asked for. Nothing you asked for was saved. Read it again and check with the person before changing it",
        McpOutcome.CONFLICT, mapOf("current" to featureValueOut(saved, feature)))
    }

    return McpToolResult.ok(mapOf("environment" to environmentOut(env), "value" to featureValueOut(saved, feature)))
  }

  private val setFeatureValue = object : Tool("set_feature_value", "Set a feature's value",
    "Change a feature's value in one environment. Pass the version get_feature_value returned: if the value has " +
      "changed since, nothing is changed and the current state is returned, so read it, check with the person, and " +
      "try again. Strategies are left as they are, and so is whether the feature is retired. Locked values can't be " +
      "changed, nor can values in an environment whose policy doesn't let AI assistants make changes.",
    McpScopes.FULL, readOnly = false,
    schema(mapOf(
      "environmentId" to id("the environment"),
      "key" to featureKey,
      "version" to integer("the version you read; 0 when no value has been set yet", 0, Int.MAX_VALUE),
      "value" to mapOf("description" to "the new value: true/false, a number, a string or JSON, as the feature's type"),
    ), listOf("environmentId", "key", "version", "value")),
    skill = McpSkill.FEATURE_VALUES) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val raw = args.raw("value") ?: throw McpInvalidArgument("`value` is required")
      return changeValue(context, args, { type, update -> parseValue(type, raw, update) },
        { saved, update, type -> !sameValue(saved, update, type) })
    }
  }

  private val retireFeature = object : Tool("retire_feature", "Retire a feature or bring it back",
    "Retire a feature in one environment, or bring it back. Its value and strategies are left as they are. Pass the " +
      "version get_feature_value returned: if the value has changed since, nothing is changed and the current state " +
      "is returned. The version is checked just before saving: if someone changes the value in between, this still " +
      "succeeds and their value is kept. A feature whose value is locked can't be retired, nor " +
      "can one in an environment whose policy doesn't let AI assistants make changes.",
    McpScopes.FULL, readOnly = false,
    schema(mapOf(
      "environmentId" to id("the environment"),
      "key" to featureKey,
      "version" to integer("the version you read; 0 when no value has been set yet", 0, Int.MAX_VALUE),
      "retired" to mapOf("type" to "boolean", "description" to "true to retire the feature, false to bring it back"),
    ), listOf("environmentId", "key", "version", "retired")),
    skill = McpSkill.RETIRE_FEATURES) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val retired = args.optionalBoolean("retired") ?: throw McpInvalidArgument("`retired` is required")
      return changeValue(context, args, { _, update -> update.retired = retired },
        { saved, _, _ -> (saved.retired == true) != retired })
    }
  }

  /** a strategy attached to a feature value, as set_strategy_value finds it */
  private class AttachedStrategy(val id: String?, val name: String?, val from: String, val value: () -> Any?,
                                 val setValue: (Any?) -> Unit) {
    fun out() = mapOf("id" to id, "name" to name, "from" to from)
  }

  /**
   * The strategies a feature value has now, in the order they are applied: its own, then the application's and the
   * portfolio's linked to it. Those a feature group applies aren't the value's, so aren't here.
   */
  private fun attachedStrategies(fv: FeatureValue): List<AttachedStrategy> =
    (fv.rolloutStrategies ?: listOf()).map { s -> AttachedStrategy(s.id, s.name, "feature value", { s.value }, { s.value = it }) } +
      (fv.rolloutStrategyInstances ?: listOf()).map { s ->
        AttachedStrategy(s.strategyId?.toString(), s.name, "application", { s.value }, { s.value = it })
      } +
      (fv.portfolioStrategyInstances ?: listOf()).map { s ->
        AttachedStrategy(s.strategyId?.toString(), s.name, "portfolio", { s.value }, { s.value = it })
      }

  /** a strategy's value as the feature's type holds it: the same check as a feature value's own */
  private fun strategyValue(type: FeatureValueType, raw: JsonNode): Any? =
    FeatureValue().also { parseValue(type, raw, it) }.value

  /** whether a strategy holds the value asked for; shared strategies' values come back as text */
  private fun sameStrategyValue(saved: Any?, asked: Any?, type: FeatureValueType): Boolean {
    if (saved == null || asked == null) return saved == asked
    return when (type) {
      FeatureValueType.NUMBER -> try {
        BigDecimal(saved.toString()).compareTo(BigDecimal(asked.toString())) == 0
      } catch (e: NumberFormatException) {
        false
      }
      else -> saved.toString() == asked.toString()
    }
  }

  private val setStrategyValue = object : Tool("set_strategy_value", "Set the value a strategy serves",
    "Change the value one strategy serves for a feature in one environment: when the strategy matches, the feature " +
      "has this value. Only for strategies the value already has (its own, and the application and portfolio " +
      "strategies linked to it), chosen by id or name as get_feature_value lists them. Nothing else changes: not " +
      "which strategies there are or their order, their rules or percentage, nor the feature's default value, lock " +
      "or retired flag. Pass the version get_feature_value returned: if the value has changed since, nothing is " +
      "changed and the current state is returned. Locked values can't be changed, nor can values in an environment " +
      "whose policy doesn't let AI assistants make changes.",
    McpScopes.FULL, readOnly = false,
    schema(mapOf(
      "environmentId" to id("the environment"),
      "key" to featureKey,
      "version" to integer("the version you read", 1, Int.MAX_VALUE),
      "strategy" to text("the strategy's id, or its name, as get_feature_value lists it"),
      "value" to mapOf("description" to "the value it serves: true/false, a number, a string or JSON, as the feature's type"),
    ), listOf("environmentId", "key", "version", "strategy", "value")),
    skill = McpSkill.STRATEGY_VALUES) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val envId = args.uuid("environmentId")
      val key = args.string("key")
      val version = args.long("version")
      val asked = args.string("strategy")
      val raw = args.raw("value") ?: throw McpInvalidArgument("`value` is required")

      val env = environment(context, envId)
      changeRefusal(env)?.let { return it }
      val feature = feature(context, env.applicationId, key)
      val type = feature.valueType!!
      val current = currentValue(context, envId, key)
        ?: return McpToolResult.error("$key has no value in ${env.name} yet, so it has no strategies", McpOutcome.INVALID)

      if (current.version != version) {
        return McpToolResult.error("this value has changed since version $version: read it again and check with " +
          "the person before changing it", McpOutcome.CONFLICT, mapOf("current" to featureValueOut(current, feature)))
      }

      if (current.locked == true) {
        return McpToolResult.error("this value is locked in ${env.name}: someone must unlock it in FeatureHub first",
          McpOutcome.DENIED)
      }

      val value = strategyValue(type, raw)

      // a copy of what was read, with only this strategy's value changed: the MR then changes only that, as an edit
      // in the admin app would, and refuses it if someone else changed it in the meantime
      val update = mapper.convertValue(current, FeatureValue::class.java)
      val attached = attachedStrategies(update)
      val matched = attached.filter { it.id != null && it.id == asked }.ifEmpty {
        attached.filter { it.name != null && it.name.equals(asked.trim(), ignoreCase = true) }
      }
      if (matched.size != 1) {
        val why = if (matched.isEmpty()) "$key in ${env.name} has no strategy `${asked.take(100)}`"
          else "more than one strategy of $key in ${env.name} is called `${asked.take(100)}`: give its id"
        return McpToolResult.error(why, McpOutcome.INVALID, mapOf("strategies" to attached.map { it.out() }))
      }
      val strategy = matched.first()
      strategy.setValue(value)

      val saved = values.updateFeatureForEnvironment(envId, key, update, context.securityContext)

      // the save merges from the version read, so a change someone made since can win over ours without an error
      val savedStrategy = attachedStrategies(saved).firstOrNull { it.from == strategy.from && it.id == strategy.id }
      if (savedStrategy == null || !sameStrategyValue(savedStrategy.value(), value, type)) {
        return McpToolResult.error("this value was changed by someone else while it was being saved, so the " +
          "strategy doesn't serve what you asked for. Read it again and check with the person before changing it",
          McpOutcome.CONFLICT, mapOf("current" to featureValueOut(saved, feature)))
      }

      return McpToolResult.ok(mapOf("environment" to environmentOut(env), "strategy" to strategy.out(),
        "value" to featureValueOut(saved, feature)))
    }
  }

  private val createFeature = object : Tool("create_feature", "Create a feature",
    "Create a feature in an application. A boolean feature starts false in every environment, and a feature of any " +
      "other type starts with no value. Each environment's policy says whether it starts locked or retired there; " +
      "where it starts locked, set_feature_value can't change it until someone unlocks it in FeatureHub. Anyone allowed " +
      "to create features gets these starting values in every environment, including ones they have no access to and " +
      "ones whose policy doesn't let AI assistants make changes.", McpScopes.FULL, readOnly = false,
    schema(mapOf(
      "applicationId" to id("the application"),
      "key" to text("the key SDKs will use: letters, digits and _"),
      "name" to text("a readable name"),
      "type" to mapOf("type" to "string", "enum" to FeatureValueType.entries.map { it.toString() }),
      "description" to text("what it is for"),
    ), listOf("applicationId", "key", "name", "type")),
    skill = McpSkill.CREATE_FEATURES) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val type = FeatureValueType.entries.firstOrNull { it.toString() == args.string("type") }
        ?: throw McpInvalidArgument("`type` must be one of ${FeatureValueType.entries.joinToString(", ")}")
      val key = args.string("key")
      val created = try {
        features.createFeaturesForApplication(args.uuid("applicationId"),
          CreateFeature().key(key).name(args.string("name")).valueType(type)
            .description(args.optionalString("description")),
          FeatureServiceDelegate.CreateFeaturesForApplicationHolder(), context.securityContext)
      } catch (e: WebApplicationException) {
        // a feature with this key already exists: a different key is needed, there is nothing to read again
        if (e.response.status == 409) {
          return McpToolResult.error("this application already has a feature with key $key", McpOutcome.INVALID)
        }
        throw e
      }
      val feature = created.firstOrNull { it.key == key }
      val note = (if (type == FeatureValueType.BOOLEAN) "it is false in every environment"
        else "it has no value in any environment yet: pass version 0 to set_feature_value to set one") +
        ". Where an environment's policy starts new values locked, someone must unlock it in FeatureHub before its value " +
        "can be changed"
      return McpToolResult.ok(mapOf("feature" to feature?.let { featureOut(it) }, "note" to note))
    }
  }

  private val updateFeatureDetails = object : Tool("update_feature_details", "Rename or describe a feature",
    "Change a feature's name or description (not its key or type). Pass the version list_features or get_feature " +
      "returned: if it has changed since, nothing is changed.",
    McpScopes.FULL, readOnly = false,
    schema(mapOf(
      "applicationId" to id("the application"),
      "key" to featureKey,
      "version" to integer("the feature's version you read", 0, Int.MAX_VALUE),
      "name" to text("the new name"),
      "description" to text("the new description"),
    ), listOf("applicationId", "key", "version")),
    skill = McpSkill.FEATURE_DETAILS) {
    override fun run(context: McpRequestContext, args: McpArguments): McpToolResult {
      val appId = args.uuid("applicationId")
      val key = args.string("key")
      val version = args.long("version")
      val name = args.optionalString("name")
      val description = args.optionalString("description")
      if (name == null && description == null) throw McpInvalidArgument("give a `name`, a `description`, or both")

      val feature = feature(context, appId, key)
      if (feature.version != version) {
        return McpToolResult.error("this feature has changed since version $version: read it again",
          McpOutcome.CONFLICT, mapOf("current" to featureOut(feature)))
      }

      val update = mapper.convertValue(feature, Feature::class.java)
      name?.let { update.name = it }
      description?.let { update.description = it }

      val saved = try {
        features.updateFeatureForApplication(appId, key, update,
          FeatureServiceDelegate.UpdateFeatureForApplicationHolder(), context.securityContext)
      } catch (e: WebApplicationException) {
        when (e.response.status) {
          // someone changed it between the check above and the save
          422 -> return McpToolResult.error("this feature has changed since version $version: read it again",
            McpOutcome.CONFLICT, mapOf("current" to featureOut(feature(context, appId, key))))
          // here a duplicate, not a change by someone else
          409 -> return McpToolResult.error("another feature of this application already has that name",
            McpOutcome.INVALID)
          else -> throw e
        }
      }
      return McpToolResult.ok(mapOf("feature" to saved.firstOrNull { it.key == key }?.let { featureOut(it) }))
    }
  }

  val registry = McpToolRegistry(listOf(
    listPortfolios, listApplications, listEnvironments, myPermissions, listFeatures, getFeature, getFeatureValue,
    featureHistory, setFeatureValue, setStrategyValue, retireFeature, createFeature, updateFeatureDetails,
  ))
}
