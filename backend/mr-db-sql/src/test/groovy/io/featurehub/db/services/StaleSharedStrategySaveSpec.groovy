package io.featurehub.db.services

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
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
 * The admin UI saves the whole feature value it loaded, even for a lock toggle. If someone else attached a shared
 * (application or portfolio) strategy after that page loaded, saving the stale copy must not detach it, and must not
 * let someone who can only lock and unlock change the strategies.
 */
class StaleSharedStrategySaveSpec extends Base3Spec {
  ApplicationRolloutStrategySqlApi applicationStrategies
  PortfolioRolloutStrategySqlApi portfolioStrategies

  def setup() {
    cacheSource = Mock(CacheSource)
    archiveStrategy = Mock(ArchiveStrategy)
    internalFeatureApi = Mock(InternalFeatureApi)
    applicationStrategies = new ApplicationRolloutStrategySqlApi(convertUtils, internalFeatureApi)
    portfolioStrategies = new PortfolioRolloutStrategySqlApi(convertUtils, internalFeatureApi)
    UpdateFeatureApi updateFeatureApi = new UpdateFeatureApiImpl(convertUtils, cacheSource, featureMessagingCloudEventPublisher)
    featureSqlApi = new FeatureSqlApi(convertUtils, rsValidator, Mock(CacheSourceFeatureGroupApi), updateFeatureApi)
  }

  PersonFeaturePermission permissions(List<RoleType> roles) {
    return new PersonFeaturePermission.Builder().person(superPerson)
      .roles(roles.toSet())
      .appRoles(ApplicationRoleType.values().toList().toSet())
      .build()
  }

  PersonFeaturePermission all() { permissions(RoleType.values().toList()) }

  PersonFeaturePermission lockOnly() { permissions([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]) }

  String createFeature() {
    def cFeature = new CreateFeature().name(ranName()).key(ranName()).valueType(FeatureValueType.BOOLEAN).description(ranName())
    applicationSqlApi.createApplicationFeature(app1.id, cFeature, superPerson, Opts.empty())
    return cFeature.key
  }

  UUID createStrategy(String kind) {
    if (kind == 'application') {
      return applicationStrategies.createStrategy(app1.id, new CreateApplicationRolloutStrategy().name(ranName()),
        superPerson.id.id, Opts.empty()).id
    }
    return portfolioStrategies.createStrategy(portfolio.id, new CreatePortfolioRolloutStrategy().name(ranName()),
      superPerson.id.id, Opts.empty()).id
  }

  static List<RolloutStrategyInstance> instances(FeatureValue fv, String kind) {
    if (kind == 'application') {
      if (fv.rolloutStrategyInstances == null) fv.rolloutStrategyInstances = []
      return fv.rolloutStrategyInstances
    }
    if (fv.portfolioStrategyInstances == null) fv.portfolioStrategyInstances = []
    return fv.portfolioStrategyInstances
  }

  static RolloutStrategyInstance instance(UUID strategyId) {
    return new RolloutStrategyInstance().strategyId(strategyId).value(true)
  }

  FeatureValue current(String key) {
    return featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
  }

  FeatureValue save(String key, FeatureValue fv, PersonFeaturePermission who) {
    return featureSqlApi.updateFeatureValueForEnvironment(env1.id, key, fv, who)
  }

  List<UUID> attached(String key, String kind) {
    return instances(current(key), kind)*.strategyId
  }

  /** a feature with the given strategies of this kind attached, in order */
  String featureWith(String kind, List<UUID> strategyIds) {
    def key = createFeature()
    def fv = current(key) ?: new FeatureValue().key(key)
    fv.value(false).locked(false)
    instances(fv, kind).addAll(strategyIds.collect { instance(it) })
    save(key, fv, all())
    return key
  }

  def "saving a stale copy to lock the feature keeps a shared strategy attached after it was loaded"() {
    given: "a feature with one shared strategy"
      def ling = createStrategy(kind)
      def key = featureWith(kind, [ling])
    and: "a page loads it"
      def stalePage = current(key)
    and: "someone else then attaches a second shared strategy"
      def orm = createStrategy(kind)
      def fresh = current(key)
      instances(fresh, kind).add(instance(orm))
      save(key, fresh, all())
    when: "the stale page saves a lock"
      stalePage.locked(true)
      save(key, stalePage, who)
    then: "both strategies are still attached, in order, and the feature is locked"
      attached(key, kind) == [ling, orm]
      current(key).locked
    where:
      kind          | who
      'application' | lockOnly()
      'application' | all()
      'portfolio'   | lockOnly()
      'portfolio'   | all()
  }

  def "a stale copy can still remove the strategies it loaded, keeping the one attached after it"() {
    given:
      def ling = createStrategy(kind)
      def kwong = createStrategy(kind)
      def key = featureWith(kind, [ling, kwong])
      def stalePage = current(key)
    and: "someone else attaches another"
      def orm = createStrategy(kind)
      def fresh = current(key)
      instances(fresh, kind).add(instance(orm))
      save(key, fresh, all())
    when: "the stale page removes one it loaded"
      instances(stalePage, kind).removeIf { it.strategyId == kwong }
      save(key, stalePage, all())
    then:
      attached(key, kind) == [ling, orm]
    where:
      kind << ['application', 'portfolio']
  }

  def "someone who can only lock and unlock cannot remove or reorder shared strategies"() {
    given:
      def ling = createStrategy(kind)
      def orm = createStrategy(kind)
      def key = featureWith(kind, [ling, orm])
    when: "they remove one"
      def page = current(key)
      instances(page, kind).removeIf { it.strategyId == orm }
      page.locked(true)
      save(key, page, lockOnly())
    then:
      thrown(FeatureApi.NoAppropriateRole)
    when: "they reorder them"
      page = current(key)
      Collections.reverse(instances(page, kind))
      page.locked(true)
      save(key, page, lockOnly())
    then:
      thrown(FeatureApi.NoAppropriateRole)
      attached(key, kind) == [ling, orm]
      !current(key).locked
    where:
      kind << ['application', 'portfolio']
  }

  def "someone who can only lock and unlock can lock and unlock a feature with shared strategies"() {
    given:
      def ling = createStrategy(kind)
      def key = featureWith(kind, [ling])
    when:
      def page = current(key)
      page.locked(true)
      save(key, page, lockOnly())
    then:
      current(key).locked
    when:
      page = current(key)
      page.locked(false)
      save(key, page, lockOnly())
    then:
      !current(key).locked
      attached(key, kind) == [ling]
    where:
      kind << ['application', 'portfolio']
  }

  def "saving a stale copy to lock the feature keeps an order someone else set after it was loaded"() {
    given:
      def ling = createStrategy(kind)
      def orm = createStrategy(kind)
      def key = featureWith(kind, [ling, orm])
      def stalePage = current(key)
    and: "someone else reorders them"
      def fresh = current(key)
      Collections.reverse(instances(fresh, kind))
      save(key, fresh, all())
    when: "the stale page saves a lock"
      stalePage.locked(true)
      save(key, stalePage, who)
    then:
      attached(key, kind) == [orm, ling]
      current(key).locked
    where:
      kind          | who
      'application' | lockOnly()
      'application' | all()
      'portfolio'   | lockOnly()
      'portfolio'   | all()
  }

  def "a client that reorders the strategies it loaded still sets the order"() {
    given:
      def ling = createStrategy(kind)
      def orm = createStrategy(kind)
      def kwong = createStrategy(kind)
      def key = featureWith(kind, [ling, orm, kwong])
    when:
      def page = current(key)
      Collections.reverse(instances(page, kind))
      save(key, page, all())
    then:
      attached(key, kind) == [kwong, orm, ling]
    where:
      kind << ['application', 'portfolio']
  }

  def "a strategy added among the ones loaded stays where it was placed"() {
    given:
      def ling = createStrategy(kind)
      def kwong = createStrategy(kind)
      def orm = createStrategy(kind)
      def key = featureWith(kind, [ling, kwong])
    when: "a strategy is added and one of the loaded ones removed, without reordering the rest"
      def fv = current(key)
      def list = instances(fv, kind)
      list.removeIf { removed.contains(it.strategyId == ling ? 'ling' : 'kwong') }
      list.add(position, instance(orm))
      save(key, fv, all())
    then:
      attached(key, kind) == expected.collect { [ling: ling, kwong: kwong, orm: orm][it] }
    where:
      kind          | removed   | position || expected
      'application' | []        | 0        || ['orm', 'ling', 'kwong']
      'application' | []        | 1        || ['ling', 'orm', 'kwong']
      'application' | ['ling']  | 1        || ['kwong', 'orm']
      'portfolio'   | []        | 0        || ['orm', 'ling', 'kwong']
      'portfolio'   | ['ling']  | 1        || ['kwong', 'orm']
  }

  def "a strategy added by a stale page is placed among the loaded ones, around one attached since"() {
    given:
      def ling = createStrategy(kind)
      def kwong = createStrategy(kind)
      def key = featureWith(kind, [ling, kwong])
      def stalePage = current(key)
    and: "someone else attaches one at the front"
      def fwend = createStrategy(kind)
      def fresh = current(key)
      instances(fresh, kind).add(0, instance(fwend))
      save(key, fresh, all())
    when: "the stale page adds one between the two it loaded"
      def orm = createStrategy(kind)
      instances(stalePage, kind).add(1, instance(orm))
      save(key, stalePage, all())
    then:
      attached(key, kind) == [fwend, ling, orm, kwong]
    where:
      kind << ['application', 'portfolio']
  }
}
