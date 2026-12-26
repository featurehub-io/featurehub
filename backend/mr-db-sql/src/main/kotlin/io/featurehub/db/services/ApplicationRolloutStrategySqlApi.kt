package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.featurehub.db.api.ApplicationRolloutStrategyApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.db.model.DbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.services.ArchiveStrategy.Companion.isoDate
import io.featurehub.mr.model.ApplicationRolloutStrategy
import io.featurehub.mr.model.ApplicationRolloutStrategyEnvironment
import io.featurehub.mr.model.ApplicationRolloutStrategyList
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.ListApplicationRolloutStrategyItem
import io.featurehub.mr.model.ListApplicationRolloutStrategyItemUser
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.SortOrder
import io.featurehub.mr.model.UpdateApplicationRolloutStrategy
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.*

class ApplicationRolloutStrategySqlApi @Inject constructor(
  private val conversions: Conversions,
  private val internalFeatureApi: InternalFeatureApi
) : ApplicationRolloutStrategyApi {

  override fun createStrategy(
    appId: UUID,
    rolloutStrategy: CreateApplicationRolloutStrategy,
    person: UUID,
    opts: Opts
  ): ApplicationRolloutStrategy?  {
    val app = conversions.byApplication(appId) ?: return null
    val p = conversions.byPerson(person) ?: return null

    val existing = QDbApplicationRolloutStrategy().application.eq(app)
      .whenArchived.isNull()
      .name.ieq(rolloutStrategy.name)
      .exists()

    if (existing) {
      throw ApplicationRolloutStrategyApi.DuplicateNameException()
    }

    // make a random code and keep flipping until we find a new unique one. Standard rollout strategies are all alphanumeric,
    // feature group strategies start with a !
    var code = Conversions.strategyCodeGenerator(applicationStrategyCodePrefix)
    while (QDbApplicationRolloutStrategy().application.id.eq(appId).shortUniqueCode.eq(code).exists()) {
      code = Conversions.strategyCodeGenerator(applicationStrategyCodePrefix)
    }

    rolloutStrategy.attributes?.let { rationaliseAttributeIds(it) }
    refuseUnsafeRegex(rolloutStrategy.attributes, null)
    val strategy = ApplicationRolloutStrategy()
      .id(UUID.randomUUID())
      .name(rolloutStrategy.name)
      .percentage(rolloutStrategy.percentage)
      .percentageAttributes(rolloutStrategy.percentageAttributes)
      .attributes(rolloutStrategy.attributes)
      .colouring(rolloutStrategy.colouring)
      .avatar(rolloutStrategy.avatar)
      .disabled(rolloutStrategy.disabled)

    val rs = with(DbApplicationRolloutStrategy(app, code, strategy)) {
      whoChanged = p
      name = rolloutStrategy.name
      id = strategy.id
      this
    }

    return try {
      save(rs)
      conversions.toApplicationRolloutStrategy(rs, opts)!!
    } catch (e: Exception) {
      throw ApplicationRolloutStrategyApi.DuplicateNameException()
    }
  }


  /** every SDK runs a strategy's regular expressions, so one that could take exponential time is refused */
  private fun refuseUnsafeRegex(
    attributes: List<RolloutStrategyAttribute>?, saved: List<RolloutStrategyAttribute>?, disabled: Boolean? = true
  ) {
    val unsafe = RolloutStrategyValidationUtils.unsafeRegexRules(attributes, saved, disabled)
    if (unsafe.isNotEmpty()) throw RolloutStrategyValidator.UnsafeRegexException(unsafe)
  }

  private fun rationaliseAttributeIds(attributes: List<RolloutStrategyAttribute>): Boolean {
    var changes = false

    attributes.forEach { attribute ->
      if (attribute.id == null || attribute.id!!.length > Conversions.strategyIdLength) {
        var id = Conversions.strategyCodeGenerator(applicationStrategyCodePrefix)
        // make sure it is unique
        while (attributes.any { id == attribute.id }) {
          id = Conversions.strategyCodeGenerator(applicationStrategyCodePrefix)
        }

        changes = true
        attribute.id = id
      }
    }

    return changes
  }


  @Transactional
  private fun save(rs: DbApplicationRolloutStrategy) {
    rs.save()
  }


  override fun updateStrategy(
    appId: UUID,
    strategyId: UUID,
    update: UpdateApplicationRolloutStrategy,
    person: UUID,
    opts: Opts
  ): ApplicationRolloutStrategy? {
    val app = conversions.byApplication(appId) ?: return null
    val p = conversions.byPerson(person) ?: return null

    val strategy = byStrategy(appId, strategyId, Opts.empty()).findOne()  ?: return null
    if (strategy.application.id == app.id) {
      var notifyAttachedFeatures = false

      val originalRolloutStrategy = InternalFeatureApi.toRolloutStrategy(strategy)

      // check if we are renaming it and if so, are we using a duplicate name
      update.name?.let { newName ->
        if (!strategy.name.equals(newName, ignoreCase = true)) {
          // is there something using the existing name?
          val existing = QDbApplicationRolloutStrategy().application
            .eq(app).name
            .ieq(update.name).whenArchived
            .isNull()
            .exists()

          if (existing) {
            throw ApplicationRolloutStrategyApi.DuplicateNameException()
          }
        }

        strategy.name = newName
        strategy.strategy.name = newName
      }

      update.percentage?.let { percent ->
        strategy.strategy.percentage = percent
        notifyAttachedFeatures = true
      }

      update.percentageAttributes?.let { percentAttrs ->
        strategy.strategy.percentageAttributes = percentAttrs
        notifyAttachedFeatures = true
      }

      update.attributes?.let { attr ->
        rationaliseAttributeIds(attr)
        refuseUnsafeRegex(attr, originalRolloutStrategy.attributes)
        strategy.strategy.attributes = attr
        notifyAttachedFeatures = true
      }

      update.avatar?.let { strategy.strategy.avatar = it }
      update.colouring?.let { strategy.strategy.colouring = it }
      update.disabled?.let {
        if (it != strategy.strategy.disabled) {
          strategy.strategy.disabled = it
          // Edge leaves out a disabled strategy, so the values it is attached to are published again
          notifyAttachedFeatures = true
        }
      }

      // a slow pattern saved before the check is kept only while the strategy is disabled: one that is on again is
      // checked. One that only isn't JavaScript never matches, so it is kept either way.
      if (strategy.strategy.disabled != true) {
        refuseUnsafeRegex(strategy.strategy.attributes, originalRolloutStrategy.attributes, false)
      }

      strategy.whoChanged = p

      return try {
        save(strategy)

        if (notifyAttachedFeatures) {
          val originalStrategiesAssociatedWithFeatureValues = strategy.sharedRolloutStrategies?.associate { it.featureValue.id to internalFeatureApi.collectFeatureValueStrategies(it.featureValue.id)  } ?: mapOf()

          // now we have to update all of the tagged features, add an additional history element, force republishing of everything associated
          strategy.sharedRolloutStrategies?.let { strategies ->
            strategies.forEach { strategyForFeatureValue ->
              internalFeatureApi.updatedApplicationStrategy(strategyForFeatureValue, originalRolloutStrategy, p,
                originalStrategiesAssociatedWithFeatureValues[strategyForFeatureValue.featureValue.id] ?: emptyList()
                )
            }
          }
        }

        conversions.toApplicationRolloutStrategy(strategy, opts)!!
      } catch (e: Exception) {
        throw ApplicationRolloutStrategyApi.DuplicateNameException()
      }
    } else {
      log.warn("Attempted violation of strategy update by {}", person)
      return null
    }
  }

  @Transactional(readOnly = true)
  override fun listStrategies(
    appId: UUID,
    page: Int,
    max: Int,
    filter: String?,
    includeArchived: Boolean,
    sortOrder: SortOrder?,
    opts: Opts
  ): ApplicationRolloutStrategyList {
    var qRS = QDbApplicationRolloutStrategy().application.id.eq(appId)

    filter?.let {
      qRS = qRS.name.ilike("%${it.lowercase()}%")
    }

    if (!includeArchived) {
      qRS = qRS.whenArchived.isNull()
    }

    if (opts.contains(FillOpts.SimplePeople)) {
      qRS = qRS.whoChanged.fetch()
    }

    val strategiesRS = if (sortOrder == SortOrder.DESC) {
      qRS.orderBy().name.desc()
    } else {
      qRS.orderBy().name.asc()
    }

    val strategies = strategiesRS.setFirstRow(page * max).setMaxRows(max).findList()
    val count = qRS.findCount()

    return ApplicationRolloutStrategyList().max(count).page(page)
      .items(strategies.mapNotNull { toListApplicationRolloutStrategyItem(it, opts) })
  }

  fun toListApplicationRolloutStrategyItem(rs: DbApplicationRolloutStrategy, opts: Opts): ListApplicationRolloutStrategyItem {
    val info = ListApplicationRolloutStrategyItem()
      .strategy(conversions.toApplicationRolloutStrategy(rs, opts)!!)
      .uniqueCode(rs.shortUniqueCode)
      .whenUpdated(rs.whenUpdated.atOffset(ZoneOffset.UTC))
      .whenCreated(rs.whenCreated.atOffset(ZoneOffset.UTC))
      .updatedBy(ListApplicationRolloutStrategyItemUser().name(rs.whoChanged.name).email(rs.whoChanged.email))

    opts.contains(FillOpts.Usage).let {
      val envs = mutableMapOf<UUID,ApplicationRolloutStrategyEnvironment>()

      QDbFeatureValue()
        .sharedRolloutStrategies.rolloutStrategy.id.eq(rs.id)
        .environment.fetch(QDbEnvironment.Alias.id, QDbEnvironment.Alias.name)
        .select(QDbFeatureValue.Alias.id).findList().forEach { fv ->
          envs.getOrPut(fv.environment.id) { ApplicationRolloutStrategyEnvironment().featuresCount(0) }.let { env ->
            env.id = fv.environment.id
            env.name = fv.environment.name
            env.featuresCount += 1
          }
        }

      info.usage = envs.values.toMutableList()
    }

    return info
  }

  @Transactional(readOnly = true)
  override fun getStrategy(appId: UUID, strategyId: UUID, opts: Opts): ApplicationRolloutStrategy? {
    return conversions.toApplicationRolloutStrategy(byStrategy(appId, strategyId, opts).findOne(), opts)
  }

  private fun byStrategy(appId: UUID, strategyId: UUID, opts: Opts): QDbApplicationRolloutStrategy {
    val qRS = QDbApplicationRolloutStrategy().application.id.eq(appId).whenArchived.isNull().id.eq(strategyId)

    if (opts.contains(FillOpts.SimplePeople)) {
      return qRS.whoChanged.fetch()
    }

    return qRS
  }

  override fun archiveStrategy(appId: UUID, strategyId: UUID, person: UUID): Boolean {
    val p = conversions.byPerson(person) ?: return  false
    val strategy = byStrategy(appId, strategyId, Opts.empty()).findOne() ?: return false

    // only update and publish if it _actually_ changed. We do this here instead of in ArchiveStrategy
    // because its not a simple publish. That class normally orchestrates it, but its simply too complex.
    if (strategy.whenArchived == null) {
      val originalRolloutStrategy = InternalFeatureApi.toRolloutStrategy(strategy)
      val originalStrategiesAssociatedWithFeatureValues = strategy.sharedRolloutStrategies?.associate { it.featureValue.id to internalFeatureApi.collectFeatureValueStrategies(it.featureValue.id)  } ?: mapOf()

      strategy.whenArchived = LocalDateTime.now()
      strategy.name = (strategy.name + Conversions.archiveSuffix + isoDate.format(strategy.whenArchived)).take(150)
      strategy.whoChanged = p
      strategy.save()

      strategy.sharedRolloutStrategies?.let { attachedStrategies ->
        // we are going go and detach all of these, which will require us to create new audit records for this
        val copy = attachedStrategies.toList()

        copy.forEach { strategyForFeatureValue ->
          // this needs to remove the connection, create an audit trail, and publish a new record to Edge, and trigger webhooks
          internalFeatureApi.detachApplicationStrategy(strategyForFeatureValue, originalRolloutStrategy, p,
            originalStrategiesAssociatedWithFeatureValues[strategyForFeatureValue.featureValue.id] ?: emptyList())
        }
      }
    }


    return true
  }

  companion object {
    private val log = LoggerFactory.getLogger(ApplicationRolloutStrategySqlApi::class.java)
    const val applicationStrategyCodePrefix = "@"
  }
}
