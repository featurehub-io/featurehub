package io.featurehub.dacha2

import io.featurehub.dacha.model.CacheEnvironment
import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.CacheFeature
import io.featurehub.dacha.model.CacheServiceAccount
import io.featurehub.dacha.model.CacheServiceAccountPermission
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.dacha.model.PublishFeatureValue
import io.featurehub.dacha.model.PublishServiceAccount
import io.featurehub.dacha2.api.Dacha2ServiceClient
import io.featurehub.mr.model.Dacha2Environment
import io.featurehub.mr.model.Dacha2ServiceAccount
import io.featurehub.mr.model.RoleType
import spock.lang.Specification

class Dacha2CacheGaugeAndFilteringSpec extends Specification {
  Dacha2ServiceClient api
  FeatureValuesFactory fvFactory
  UUID envId
  UUID filterId
  Dacha2BaseCache cache

  def setup() {
    api = Mock()
    fvFactory = new FeatureValuesFactoryImpl()
    envId = UUID.randomUUID()
    filterId = UUID.randomUUID()
  }

  def cleanup() {
    cache?.closeCache()
  }

  static Dacha2BaseCache newCache(String impl, Dacha2ServiceClient api, FeatureValuesFactory fvFactory) {
    switch (impl) {
      case 'caffeine': return new Dacha2NewCacheImpl(api, fvFactory)
      case 'guava': return new Dacha2CacheImpl(api, fvFactory)
      case 'passthrough': return new Dacha2PassthroughImpl(api, fvFactory)
      default: throw new IllegalArgumentException(impl)
    }
  }

  static double featuresGauge(def cache) {
    cache.resetMetricCounters()
    return Dacha2NewCacheImpl.gaugeFeaturesInCache.get()
  }

  CacheEnvironmentFeature feature(String key, List<UUID> filters = null) {
    return new CacheEnvironmentFeature().feature(new CacheFeature().id(UUID.randomUUID()).key(key).version(1).filters(filters))
  }

  PublishFeatureValue featureEvent(PublishAction action, CacheEnvironmentFeature feature) {
    return new PublishFeatureValue().action(action).environmentId(envId).feature(feature)
  }

  CacheServiceAccount filteredServiceAccount() {
    return new CacheServiceAccount().id(UUID.randomUUID()).version(1)
      .apiKeyClientSide('ling*orm').apiKeyServerSide('ling-orm')
      .filters([filterId])
      .permissions([new CacheServiceAccountPermission().environmentId(envId).permissions([RoleType.READ])])
  }

  def "closing a cache sets the features gauge to zero, as nothing is cached any more (#impl)"() {
    given:
      cache = newCache(impl, api, fvFactory)
      cache.updateEnvironment(new PublishEnvironment().action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([feature('juad'), feature('fwend')]).serviceAccounts([]))
      assert featuresGauge(cache) == 2
    when:
      cache.closeCache()
    then:
      Dacha2NewCacheImpl.gaugeFeaturesInCache.get() == 0
    where:
      impl << ['caffeine', 'guava']
  }

  def "the features gauge counts environments and features however they arrive and leave (#impl)"() {
    given:
      cache = newCache(impl, api, fvFactory)
      def pastry = feature('kwong_pastry')
    when: "an environment arrives by event with two features"
      cache.updateEnvironment(new PublishEnvironment().action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([pastry, feature('char_siu')]).serviceAccounts([]))
    then:
      featuresGauge(cache) == 2
    when: "a new feature arrives by event"
      cache.updateFeature(featureEvent(PublishAction.CREATE, feature('tofu')))
    then:
      featuresGauge(cache) == 3
    when: "a feature is deleted by event"
      cache.updateFeature(featureEvent(PublishAction.DELETE, pastry))
    then:
      featuresGauge(cache) == 2
    when: "the environment is deleted, and then evicted again by recovery"
      cache.updateEnvironment(new PublishEnvironment().action(PublishAction.DELETE).environment(new CacheEnvironment().id(envId)))
      cache.invalidateEntries([envId] as Set, [] as Set)
    then:
      featuresGauge(cache) == 0
    where:
      impl << ['caffeine', 'guava']
  }

  def "a service account's filters are applied only when filtering is allowed (#impl)"() {
    given:
      cache = newCache(impl, api, fvFactory)
      api.getEnvironment(envId, _) >> new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([feature('kwong_pastry', [filterId]), feature('orm_secret')]).serviceAccounts([]))
      api.getServiceAccount('ling*orm', _) >> new Dacha2ServiceAccount().serviceAccount(filteredServiceAccount())
    expect:
      cache.getFeatureCollection(envId, 'ling*orm', true).features.getFeatures()*.feature*.key == ['kwong_pastry']
      cache.getFeatureCollection(envId, 'ling*orm', false).features.getFeatures()*.feature*.key.sort() == ['kwong_pastry', 'orm_secret']
    where:
      impl << ['caffeine', 'guava', 'passthrough']
  }

  def "the delegating cache passes allowFiltering on to the cache it uses"() {
    given:
      def delegating = new Dacha2DelegatingCache(api, fvFactory)
      cache = delegating
      api.getEnvironment(envId, _) >> new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([feature('kwong_pastry', [filterId]), feature('orm_secret')]).serviceAccounts([]))
      api.getServiceAccount('ling*orm', _) >> new Dacha2ServiceAccount().serviceAccount(filteredServiceAccount())
    expect: "uncached (passthrough)"
      delegating.getFeatureCollection(envId, 'ling*orm', false).features.getFeatures().size() == 2
      delegating.getFeatureCollection(envId, 'ling*orm', true).features.getFeatures().size() == 1
    when: "cached"
      delegating.enableCache(true)
    then:
      delegating.getFeatureCollection(envId, 'ling*orm', false).features.getFeatures().size() == 2
      delegating.getFeatureCollection(envId, 'ling*orm', true).features.getFeatures().size() == 1
  }

  def "a service account with no access to the environment gives nothing (#impl)"() {
    given:
      cache = newCache(impl, api, fvFactory)
      api.getServiceAccount('ling*orm', _) >> new Dacha2ServiceAccount().serviceAccount(filteredServiceAccount())
    expect:
      cache.getFeatureCollection(UUID.randomUUID(), 'ling*orm', true) == null
    where:
      impl << ['caffeine', 'guava']
  }
}
