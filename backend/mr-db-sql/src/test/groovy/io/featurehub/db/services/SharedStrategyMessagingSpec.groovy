package io.featurehub.db.services

import io.featurehub.mr.model.UpdatePortfolioRolloutStrategy
import io.featurehub.mr.model.UpdateApplicationRolloutStrategy
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.db.api.Opts
import io.featurehub.db.api.TrackingEventApi
import io.featurehub.messaging.model.StrategyUpdateType
import io.featurehub.messaging.service.FeatureMessagingCloudEventPublisherImpl
import io.featurehub.utils.ExecutorSupplier
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbStrategyForFeatureValue
import io.featurehub.db.model.DbPortfolioStrategyForFeatureValue
import io.featurehub.db.model.DbApplicationRolloutStrategy
import io.featurehub.db.model.DbPortfolioRolloutStrategy
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategyInstance

/**
 * What a save does with shared (application and portfolio) strategies, and what it tells webhooks about it.
 */
class SharedStrategyMessagingSpec extends Base3Spec {
  ApplicationRolloutStrategySqlApi applicationStrategies
  PortfolioRolloutStrategySqlApi portfolioStrategies
  FeatureMessagingPublisher messaging
  List<FeatureMessagingParameter> messages
  UUID envId // env1, the environment every test saves to

  def setup() {
    cacheSource = Mock(CacheSource)
    messages = []
    messaging = Mock(FeatureMessagingPublisher) {
      publish(_, _) >> { FeatureMessagingParameter p, UUID orgId -> messages << p }
    }
    def internal = new InternalFeatureSqlApi(convertUtils, cacheSource, messaging)
    applicationStrategies = new ApplicationRolloutStrategySqlApi(convertUtils, internal)
    portfolioStrategies = new PortfolioRolloutStrategySqlApi(convertUtils, internal)
    featureSqlApi = new FeatureSqlApi(convertUtils, rsValidator, Mock(CacheSourceFeatureGroupApi),
      new UpdateFeatureApiImpl(convertUtils, cacheSource, messaging))
    envId = env1.id
  }

  // Groovy reads InternalFeatureApi.Companion as the nested class, not the companion object
  static final def companion = InternalFeatureApi.getField('Companion').get(null)

  static Integer reported(def sharedStrategy) {
    return companion.toRolloutStrategy(sharedStrategy).percentage
  }

  PersonFeaturePermission all() {
    return new PersonFeaturePermission.Builder().person(superPerson)
      .roles(RoleType.values().toList().toSet())
      .appRoles(ApplicationRoleType.values().toList().toSet())
      .build()
  }

  // a boolean feature is given a value in each environment when it is created, other types are not
  String createFeature(FeatureValueType type = FeatureValueType.BOOLEAN) {
    def cFeature = new CreateFeature().name(ranName()).key(ranName()).valueType(type).description(ranName())
    applicationSqlApi.createApplicationFeature(app1.id, cFeature, superPerson, Opts.empty())
    return cFeature.key
  }

  UUID createStrategy(String kind, Integer percentage = null) {
    if (kind == 'application') {
      return applicationStrategies.createStrategy(app1.id, new CreateApplicationRolloutStrategy().name(ranName()).percentage(percentage),
        superPerson.id.id, Opts.empty()).id
    }
    return portfolioStrategies.createStrategy(portfolio.id, new CreatePortfolioRolloutStrategy().name(ranName()).percentage(percentage),
      superPerson.id.id, Opts.empty()).id
  }

  // changes only the strategy's rules, not its percentage
  void changeRules(String kind, UUID strategyId) {
    def rules = [new RolloutStrategyAttribute().fieldName('country').conditional(RolloutStrategyAttributeConditional.EQUALS)
                   .type(RolloutStrategyFieldType.STRING).values(['isaan'])]
    if (kind == 'application') {
      applicationStrategies.updateStrategy(app1.id, strategyId, new UpdateApplicationRolloutStrategy().attributes(rules),
        superPerson.id.id, Opts.empty())
    } else {
      portfolioStrategies.updateStrategy(portfolio.id, strategyId, new UpdatePortfolioRolloutStrategy().attributes(rules),
        superPerson.id.id, Opts.empty())
    }
  }

  // the strategy update in each message, keyed by the feature it was for
  Map<String, Object> strategyUpdatesByFeature(String kind) {
    return messages.collectEntries { m ->
      def updates = kind == 'application' ? m.applicationStrategyUpdates : m.portfolioStrategyUpdates
      [(m.featureValue.feature.key): updates.updated[0]]
    }
  }

  void archive(String kind, UUID strategyId) {
    if (kind == 'application') {
      applicationStrategies.archiveStrategy(app1.id, strategyId, superPerson.id.id)
    } else {
      portfolioStrategies.archiveStrategy(portfolio.id, strategyId, superPerson.id.id)
    }
  }

  FeatureValue withStrategy(FeatureValue fv, String kind, UUID strategyId, Integer percentageOverride = null) {
    def rsi = new RolloutStrategyInstance().strategyId(strategyId).value(true).percentageOverride(percentageOverride)
    if (kind == 'application') {
      fv.addRolloutStrategyInstancesItem(rsi)
    } else {
      fv.addPortfolioStrategyInstancesItem(rsi)
    }
    return fv
  }

  FeatureValue currentValue(String key) {
    return featureSqlApi.getFeatureValueForEnvironment(envId, key, Opts.empty())
  }

  // creating a feature gives it a value in each environment
  FeatureValue firstSave(String key) {
    featureSqlApi.updateFeatureValueForEnvironment(envId, key, currentValue(key).value(false).locked(false), all())
    return currentValue(key)
  }

  // a string feature with no value in the environment, as in data from before every feature had one in every
  // environment, so the next save takes the path that makes it first
  String featureWithNoValue() {
    def key = createFeature(FeatureValueType.STRING)
    def id = currentValue(key).id
    db.sqlUpdate("delete from fh_fv_version where id = :id").setParameter("id", id).execute()
    db.sqlUpdate("delete from fh_env_feature_strategy where id = :id").setParameter("id", id).execute()
    assert currentValue(key) == null
    return key
  }

  FeatureValue newValue(String key) {
    return new FeatureValue().key(key).value('kwong pastry').locked(false)
  }

  List attachedTo(String key, String kind) {
    def dbFv = Finder.findFeatureValue(envId, key)
    return kind == 'application' ? dbFv.sharedRolloutStrategies : dbFv.sharedPortfolioRolloutStrategies
  }

  def "a save from a page loaded before a #kind strategy was archived does not attach it again (#when)"() {
    given:
      def key = existing ? createFeature() : featureWithNoValue()
      def strategyId = createStrategy(kind)
      FeatureValue fv = existing ? firstSave(key) : newValue(key)
    and: "the strategy is archived after the page loaded"
      archive(kind, strategyId)
    when: "the page saves, with the archived strategy added"
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, withStrategy(fv, kind, strategyId).value(saved), all())
    then:
      attachedTo(key, kind).isEmpty()
      currentValue(key).value == saved
    where:
      kind          | existing
      'application' | true
      'application' | false
      'portfolio'   | true
      'portfolio'   | false
      when = existing ? 'updating a value' : 'creating a value'
      saved = existing ? true : 'orm'
  }

  PersonFeaturePermission lockOnly() {
    return new PersonFeaturePermission.Builder().person(superPerson)
      .roles([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK].toSet())
      .appRoles([].toSet())
      .build()
  }

  def "someone who can only lock can still lock from a page loaded before an attached #kind strategy was archived"() {
    given: "the page loads with the strategy attached"
      def key = createFeature()
      def strategyId = createStrategy(kind)
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, withStrategy(firstSave(key), kind, strategyId), all())
      def stalePage = currentValue(key)
    and: "the strategy is archived, which detaches it"
      archive(kind, strategyId)
    when: "the stale page only changes the lock"
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, stalePage.locked(true), lockOnly())
    then:
      currentValue(key).locked
      attachedTo(key, kind).isEmpty()
    where:
      kind << ['application', 'portfolio']
  }

  def "a #kind strategy that isn't archived is still attached"() {
    given:
      def key = createFeature()
      def strategyId = createStrategy(kind)
      def fv = firstSave(key)
    when:
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, withStrategy(fv, kind, strategyId), all())
    then:
      attachedTo(key, kind).size() == 1
    where:
      kind << ['application', 'portfolio']
  }

  def "a shared strategy attached with a percentage override is reported with that percentage"() {
    given:
      def appStrategy = db.find(DbApplicationRolloutStrategy, createStrategy('application', 20))
      def portStrategy = db.find(DbPortfolioRolloutStrategy, createStrategy('portfolio', 20))
    expect:
      reported(new DbStrategyForFeatureValue.Builder().rolloutStrategy(appStrategy).value('true').percentageOverride(40).build()) == 40
      reported(new DbStrategyForFeatureValue.Builder().rolloutStrategy(appStrategy).value('true').build()) == 20
      reported(new DbPortfolioStrategyForFeatureValue.Builder().rolloutStrategy(portStrategy).value('true').percentageOverride(40).build()) == 40
      reported(new DbPortfolioStrategyForFeatureValue.Builder().rolloutStrategy(portStrategy).value('true').build()) == 20
  }

  def "the webhook for a missing value's first save with an overridden #kind strategy carries the override"() {
    given:
      def key = featureWithNoValue()
      def strategyId = createStrategy(kind, 20)
    when:
      featureSqlApi.updateFeatureValueForEnvironment(envId, key,
        withStrategy(newValue(key), kind, strategyId, 40), all())
    then: "the value made first has its created webhook, and the save has its own"
      messages*.operation == [FeatureMessagingOperation.CREATE, FeatureMessagingOperation.UPDATE]
      def saved = messages[1]
      def updates = kind == 'application' ? saved.applicationStrategyUpdates : saved.portfolioStrategyUpdates
      updates.updated*.new*.percentage == [40]
    where:
      kind << ['application', 'portfolio']
  }

  def "an update's webhook has the new version as current and the one it replaced as previous"() {
    given:
      def key = createFeature()
      def fv = firstSave(key)
      def before = Finder.findFeatureValue(envId, key).version
      messages.clear()
    when:
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, fv.value(true), all())
    then:
      def after = Finder.findFeatureValue(envId, key).version
      after == before + 1
      messages.size() == 1
      messages[0].versionUpdate.updated == after
      messages[0].versionUpdate.previous == before
  }

  def "a missing value's first save has the saved version as current, and the one it was made with as previous"() {
    given:
      def key = featureWithNoValue()
    when:
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, newValue(key), all())
    then:
      messages.size() == 2
      messages[1].versionUpdate.updated == Finder.findFeatureValue(envId, key).version
      messages[1].versionUpdate.previous == 1
      currentValue(key).valueString == 'kwong pastry'
  }

  def "archiving a strategy detaches it, and that webhook has the new version as current"() {
    given:
      def key = createFeature()
      def strategyId = createStrategy('application')
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, withStrategy(firstSave(key), 'application', strategyId), all())
      def before = Finder.findFeatureValue(envId, key).version
      messages.clear()
    when:
      archive('application', strategyId)
    then:
      def after = Finder.findFeatureValue(envId, key).version
      after > before
      messages.size() == 1
      messages[0].versionUpdate.updated == after
      messages[0].versionUpdate.previous == after - 1
  }

  def "changing a #kind strategy's rules reports each feature value's own percentage, before and after"() {
    given: "one strategy at 20%, attached to ling with a 40% override and to orm without one"
      def strategyId = createStrategy(kind, 20)
      def ling = createFeature()
      def orm = createFeature()
      featureSqlApi.updateFeatureValueForEnvironment(envId, ling, withStrategy(firstSave(ling), kind, strategyId, 40), all())
      featureSqlApi.updateFeatureValueForEnvironment(envId, orm, withStrategy(firstSave(orm), kind, strategyId), all())
      messages.clear()
    when:
      changeRules(kind, strategyId)
    then: "the percentage didn't change for either, so neither message says it did"
      def byFeature = strategyUpdatesByFeature(kind)
      byFeature[ling].type == 'changed'
      [byFeature[ling].old.percentage, byFeature[ling].new.percentage] == [40, 40]
      [byFeature[orm].old.percentage, byFeature[orm].new.percentage] == [20, 20]
    where:
      kind << ['application', 'portfolio']
  }

  def "a change to a #kind strategy, and its removal, can be sent to the integrations"() {
    given: "what turns a change into the message an integration is sent"
      def publisher = new FeatureMessagingCloudEventPublisherImpl(Mock(ExecutorSupplier), Mock(TrackingEventApi))
      def key = createFeature()
      def strategyId = createStrategy(kind, 20)
      featureSqlApi.updateFeatureValueForEnvironment(envId, key, withStrategy(firstSave(key), kind, strategyId), all())
      messages.clear()
    when:
      changeRules(kind, strategyId)
      archive(kind, strategyId)
      def sent = messages.collect { publisher.toFeatureMessagingUpdate(it) }
        .collectMany { kind == 'application' ? it.applicationStrategiesUpdated : it.portfolioStrategiesUpdated }
    then:
      sent*.updateType == [StrategyUpdateType.CHANGED, StrategyUpdateType.DELETED]
      sent[0].newStrategy.attributes[0].values == ['isaan']
    where:
      kind << ['application', 'portfolio']
  }

  def "archiving a #kind strategy reports each feature value's own percentage for what was removed"() {
    given:
      def strategyId = createStrategy(kind, 20)
      def ling = createFeature()
      def orm = createFeature()
      featureSqlApi.updateFeatureValueForEnvironment(envId, ling, withStrategy(firstSave(ling), kind, strategyId, 40), all())
      featureSqlApi.updateFeatureValueForEnvironment(envId, orm, withStrategy(firstSave(orm), kind, strategyId), all())
      messages.clear()
    when:
      archive(kind, strategyId)
    then:
      def byFeature = strategyUpdatesByFeature(kind)
      byFeature[ling].type == 'deleted'
      byFeature[ling].old.percentage == 40
      byFeature[ling].new == null
      byFeature[orm].old.percentage == 20
    where:
      kind << ['application', 'portfolio']
  }
}
