package io.featurehub.dacha2

import io.featurehub.dacha.model.CacheEnvironment
import io.featurehub.dacha.model.CacheServiceAccount
import io.featurehub.dacha.model.CacheServiceAccountPermission
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.dacha.model.PublishServiceAccount
import io.featurehub.dacha2.api.Dacha2ServiceClient
import io.featurehub.mr.model.Dacha2Environment
import io.featurehub.mr.model.Dacha2ServiceAccount
import io.featurehub.mr.model.RoleType
import spock.lang.Specification

/**
 * serviceAccountCache (id -> service account) is half the size of serviceAccountApiKeyCache (api key -> service
 * account) and evicts on its own. A service account it has evicted can still be served by its api keys, so deleting
 * it, or resetting one of its keys, must still stop those keys working.
 */
class EvictedServiceAccountSpec extends Specification {
  Dacha2ServiceClient api
  Dacha2Cache cache
  UUID envId
  UUID saId
  String oldServerKey = "kwong-server-old"
  String newServerKey = "kwong-server-new"
  String clientKey = "kwong*client"

  def setup() {
    api = Mock()
    envId = UUID.randomUUID()
    saId = UUID.randomUUID()
    api.getEnvironment(envId, _) >> new Dacha2Environment().env(new PublishEnvironment()
      .environment(new CacheEnvironment().id(envId).version(1)).featureValues([]))
  }

  def cleanup() {
    cache?.closeCache()
    System.clearProperty("dacha2.cache.all-updates")
  }

  Dacha2Cache makeCache(String implementation) {
    def factory = new FeatureValuesFactoryImpl()
    return implementation == "new" ? new Dacha2NewCacheImpl(api, factory) : new Dacha2CacheImpl(api, factory)
  }

  CacheServiceAccount serviceAccount(long version, String serverKey) {
    return new CacheServiceAccount().id(saId).version(version)
      .apiKeyServerSide(serverKey).apiKeyClientSide(clientKey)
      .permissions([new CacheServiceAccountPermission().environmentId(envId).permissions([RoleType.READ])])
  }

  // what MR publishes when a service account is deleted: only the id, blank keys
  PublishServiceAccount deleteEvent() {
    return new PublishServiceAccount().action(PublishAction.DELETE).serviceAccount(
      new CacheServiceAccount().id(saId).version(Long.MAX_VALUE).apiKeyServerSide("").apiKeyClientSide("")
        .permissions([new CacheServiceAccountPermission().environmentId(envId).permissions([RoleType.READ])]))
  }

  void evictFromServiceAccountCache() {
    if (cache instanceof Dacha2NewCacheImpl) {
      cache.serviceAccountCache.invalidateAll()
    } else {
      (cache as Dacha2CacheImpl).serviceAccountCache.invalidateAll()
    }
  }

  def "deleting a service account that serviceAccountCache has evicted stops its keys working"() {
    given:
      cache = makeCache(implementation)
      1 * api.getServiceAccount(oldServerKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1, oldServerKey))
    and: "its keys are used, then it is evicted from serviceAccountCache only"
      def before = cache.getFeatureCollection(envId, oldServerKey, true)
      evictFromServiceAccountCache()
    when: "it is deleted"
      cache.updateServiceAccount(deleteEvent())
    then: "neither key works, and MR isn't asked: the keys are known to be gone"
      before != null
      cache.getFeatureCollection(envId, oldServerKey, true) == null
      cache.getFeatureCollection(envId, clientKey, true) == null
      0 * api.getServiceAccount(_, _)
    where:
      implementation << ["new", "guava"]
  }

  def "deleting a service account still held in serviceAccountCache stops its keys working"() {
    given:
      cache = makeCache(implementation)
      1 * api.getServiceAccount(oldServerKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1, oldServerKey))
    and: "its keys are used"
      def before = cache.getFeatureCollection(envId, oldServerKey, true)
    when:
      cache.updateServiceAccount(deleteEvent())
    then:
      before != null
      cache.getFeatureCollection(envId, oldServerKey, true) == null
      cache.getFeatureCollection(envId, clientKey, true) == null
      0 * api.getServiceAccount(_, _)
    where:
      implementation << ["new", "guava"]
  }

  def "resetting a key of a service account that serviceAccountCache has evicted stops the old key working"() {
    given:
      if (!cacheAllUpdates) System.setProperty("dacha2.cache.all-updates", "false")
      cache = makeCache(implementation)
      1 * api.getServiceAccount(oldServerKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1, oldServerKey))
    and: "its keys are used, then it is evicted from serviceAccountCache only"
      def before = cache.getFeatureCollection(envId, oldServerKey, true)
      evictFromServiceAccountCache()
    when: "its server key is reset"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE)
        .serviceAccount(serviceAccount(2, newServerKey)))
    then: "the old key no longer works, without asking MR"
      before != null
      cache.getFeatureCollection(envId, oldServerKey, true) == null
      0 * api.getServiceAccount(oldServerKey, _)
    when: "the new key is used"
      def after = cache.getFeatureCollection(envId, newServerKey, true)
    then: "it works (from the update when caching all updates, otherwise from MR)"
      after != null
      (cacheAllUpdates ? 0 : 1) * api.getServiceAccount(newServerKey, _) >>
        new Dacha2ServiceAccount().serviceAccount(serviceAccount(2, newServerKey))
    where:
      implementation | cacheAllUpdates
      "new"          | true
      "guava"        | true
      "new"          | false
      "guava"        | false
  }

  def "an older update for an evicted service account doesn't stop its newer key working"() {
    given:
      cache = makeCache(implementation)
      1 * api.getServiceAccount(newServerKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(3, newServerKey))
    when:
      cache.getFeatureCollection(envId, newServerKey, true)
      evictFromServiceAccountCache()
    and: "an update from before the key reset arrives late"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE)
        .serviceAccount(serviceAccount(2, oldServerKey)))
    then:
      cache.getFeatureCollection(envId, newServerKey, true) != null
    where:
      implementation << ["new", "guava"]
  }

  def "revoking an environment from an evicted service account stops its unchanged keys getting it, when not caching all updates"() {
    given:
      System.setProperty("dacha2.cache.all-updates", "false")
      cache = makeCache(implementation)
      1 * api.getServiceAccount(oldServerKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1, oldServerKey))
    and: "its key is used, then it is evicted from serviceAccountCache only"
      def before = cache.getFeatureCollection(envId, oldServerKey, true)
      evictFromServiceAccountCache()
    when: "the environment is taken away from it, and its key is used again"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE)
        .serviceAccount(serviceAccount(2, oldServerKey).permissions([])))
      def after = cache.getFeatureCollection(envId, oldServerKey, true)
    then: "MR is asked again, and the key no longer gets the environment"
      before != null
      after == null
      1 * api.getServiceAccount(oldServerKey, _) >>
        new Dacha2ServiceAccount().serviceAccount(serviceAccount(2, oldServerKey).permissions([]))
    where:
      implementation << ["new", "guava"]
  }

  def "an older update for an evicted service account doesn't make its unchanged keys reload, when not caching all updates"() {
    given:
      System.setProperty("dacha2.cache.all-updates", "false")
      cache = makeCache(implementation)
      1 * api.getServiceAccount(oldServerKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(3, oldServerKey))
    and:
      cache.getFeatureCollection(envId, oldServerKey, true)
      evictFromServiceAccountCache()
    when:
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE)
        .serviceAccount(serviceAccount(2, oldServerKey)))
      def after = cache.getFeatureCollection(envId, oldServerKey, true)
    then:
      after != null
      0 * api.getServiceAccount(_, _)
    where:
      implementation << ["new", "guava"]
  }

  def "deleting an environment clears the permissions cached for it"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(oldServerKey, _) >> new Dacha2ServiceAccount().serviceAccount(serviceAccount(1, oldServerKey))
    when:
      cache.getFeatureCollection(envId, oldServerKey, true)
      def cachedBefore = cache.permsCache.asMap().keySet().findAll { it.startsWith("$envId/") }
      cache.updateEnvironment(new PublishEnvironment().action(PublishAction.DELETE)
        .environment(new CacheEnvironment().id(envId).version(Long.MAX_VALUE)).featureValues([]))
    then:
      cachedBefore == ["$envId/$oldServerKey".toString()] as Set
      cache.permsCache.asMap().keySet().findAll { it.startsWith("$envId/") }.isEmpty()
    where:
      implementation << ["new", "guava"]
  }
}
