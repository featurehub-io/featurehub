package io.featurehub.dacha2

import io.featurehub.dacha.model.CacheEnvironment
import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.CacheFeature
import io.featurehub.dacha.model.CacheFeatureValue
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
import jakarta.ws.rs.NotFoundException
import spock.lang.Specification

import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * MR's cache events can reach Dacha2 out of order. An event sent before a delete but arriving after it must not bring
 * back what was deleted, in either cache implementation.
 */
class LateEventsAfterDeleteSpec extends Specification {
  Dacha2ServiceClient api
  Dacha2Cache cache
  UUID envId
  UUID saId
  String serverKey = "ling-server"
  String clientKey = "ling*client"

  def setup() {
    api = Mock()
    envId = UUID.randomUUID()
    saId = UUID.randomUUID()
  }

  def cleanup() {
    cache?.closeCache()
  }

  Dacha2Cache makeCache(String implementation) {
    def factory = new FeatureValuesFactoryImpl()
    return implementation == "new" ? new Dacha2NewCacheImpl(api, factory) : new Dacha2CacheImpl(api, factory)
  }

  CacheServiceAccount serviceAccount(long version) {
    return new CacheServiceAccount().id(saId).version(version)
      .apiKeyServerSide(serverKey).apiKeyClientSide(clientKey)
      .permissions([new CacheServiceAccountPermission().environmentId(envId).permissions([RoleType.READ])])
  }

  CacheEnvironmentFeature feature(UUID featureId, long version, boolean value) {
    return new CacheEnvironmentFeature()
      .feature(new CacheFeature().id(featureId).key("kwong").version(version))
      .value(new CacheFeatureValue().id(featureId).key("kwong").version(version).value(value))
  }

  Dacha2Environment environment(long version, List<CacheEnvironmentFeature> features = []) {
    return new Dacha2Environment().env(new PublishEnvironment()
      .environment(new CacheEnvironment().id(envId).version(version)).featureValues(features))
  }

  PublishEnvironment environmentEvent(PublishAction action, long version) {
    return new PublishEnvironment().action(action)
      .environment(new CacheEnvironment().id(envId).version(version)).featureValues([])
  }

  def "a late update to a deleted environment does not bring it back: MR is asked"() {
    given:
      cache = makeCache(implementation)
    when: "the environment is read, then deleted"
      def before = cache.getFeatureCollection(envId, serverKey, true)
      cache.updateEnvironment(environmentEvent(PublishAction.DELETE, Long.MAX_VALUE))
    and: "an update sent before the delete arrives after it"
      cache.updateEnvironment(environmentEvent(PublishAction.UPDATE, 4))
      def after = cache.getFeatureCollection(envId, serverKey, true)
    then:
      before != null
      after == null
      1 * api.getServiceAccount(serverKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1))
      2 * api.getEnvironment(envId, _) >>> [environment(3)] >> { throw new NotFoundException() }
    where:
      implementation << ["new", "guava"]
  }

  def "a late update to a deleted service account does not bring it back: MR is asked"() {
    given:
      cache = makeCache(implementation)
    when: "the service account is read, then deleted"
      def before = cache.getFeatureCollection(envId, serverKey, true)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.DELETE)
        .serviceAccount(serviceAccount(Long.MAX_VALUE)))
    and: "an update sent before the delete arrives after it"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE).serviceAccount(serviceAccount(2)))
      def after = cache.getFeatureCollection(envId, serverKey, true)
    then:
      before != null
      after == null
      2 * api.getServiceAccount(serverKey, _) >>> [new Dacha2ServiceAccount().serviceAccount(serviceAccount(1))] >>
        { throw new NotFoundException() }
      1 * api.getEnvironment(envId, _) >> environment(1)
    where:
      implementation << ["new", "guava"]
  }

  def "a late update to a deleted feature does not bring it back, but bringing the feature back does"() {
    given:
      cache = makeCache(implementation)
      def featureId = UUID.randomUUID()
      api.getServiceAccount(serverKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1))
      api.getEnvironment(envId, _) >> environment(1, [feature(featureId, 2, true)])
    and:
      def features = { -> cache.getFeatureCollection(envId, serverKey, true).features.features.collect { it.feature.id } }
    when: "the feature is deleted"
      def before = features()
      cache.updateFeature(new PublishFeatureValue().action(PublishAction.DELETE).environmentId(envId)
        .feature(feature(featureId, 2, true)))
    and: "a change sent before the delete arrives after it"
      cache.updateFeature(new PublishFeatureValue().action(PublishAction.UPDATE).environmentId(envId)
        .feature(feature(featureId, 2, false)))
    then:
      before == [featureId]
      features() == []
    when: "the feature is brought back (unarchived), which raises its version"
      cache.updateFeature(new PublishFeatureValue().action(PublishAction.UPDATE).environmentId(envId)
        .feature(feature(featureId, 3, true)))
    then:
      features() == [featureId]
    where:
      implementation << ["new", "guava"]
  }

  def "a delete and a late update for a feature, handled at the same time, never leave the feature in the cache"() {
    given: "a cached environment"
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1))
      api.getEnvironment(envId, _) >> environment(1)
      cache.getFeatureCollection(envId, serverKey, true)
      def pool = Executors.newFixedThreadPool(2)
      def barrier = new CyclicBarrier(2)
      def resurrected = 0
    when: "many times over, a feature is deleted while an update from before the delete is handled"
      2000.times {
        def featureId = UUID.randomUUID()
        cache.updateFeature(new PublishFeatureValue().action(PublishAction.CREATE).environmentId(envId)
          .feature(feature(featureId, 2, true)))
        def delete = pool.submit {
          barrier.await()
          cache.updateFeature(new PublishFeatureValue().action(PublishAction.DELETE).environmentId(envId)
            .feature(feature(featureId, 2, true)))
        }
        def late = pool.submit {
          barrier.await()
          cache.updateFeature(new PublishFeatureValue().action(PublishAction.UPDATE).environmentId(envId)
            .feature(feature(featureId, 2, false)))
        }
        delete.get(5, TimeUnit.SECONDS)
        late.get(5, TimeUnit.SECONDS)
        if (cache.getFeatureCollection(envId, serverKey, true).features.features.any { it.feature.id == featureId }) {
          resurrected++
        }
      }
    then:
      resurrected == 0
    cleanup:
      pool?.shutdownNow()
    where:
      implementation << ["new", "guava"]
  }

  def "events for things that were not deleted are unaffected"() {
    given:
      cache = makeCache(implementation)
      def featureId = UUID.randomUUID()
      api.getServiceAccount(serverKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1))
      api.getEnvironment(envId, _) >> environment(1)
    when:
      cache.getFeatureCollection(envId, serverKey, true)
      cache.updateFeature(new PublishFeatureValue().action(PublishAction.CREATE).environmentId(envId)
        .feature(feature(featureId, 1, true)))
      cache.updateEnvironment(environmentEvent(PublishAction.UPDATE, 2))
    then:
      cache.getFeatureCollection(envId, serverKey, true).features.environment.environment.version == 2
    where:
      implementation << ["new", "guava"]
  }
}
