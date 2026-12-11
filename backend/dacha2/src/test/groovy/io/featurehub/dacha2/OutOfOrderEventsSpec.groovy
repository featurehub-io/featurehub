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

import java.util.concurrent.TimeUnit

/**
 * MR's cache events reach Dacha2 in any order (Pub/Sub keeps none, and MR and Dacha2 both publish and handle them from
 * thread pools), they can arrive while what they change is being loaded from MR, and the caches evict on their own.
 * Each event type is checked here for the orders that can go wrong, in both cache implementations.
 */
class OutOfOrderEventsSpec extends Specification {
  Dacha2ServiceClient api
  Dacha2Cache cache
  UUID envId
  UUID saId
  UUID featureId
  String serverKey = "orm-server"
  String newServerKey = "orm-server-reset"
  String clientKey = "orm*client"

  def setup() {
    api = Mock()
    envId = UUID.randomUUID()
    saId = UUID.randomUUID()
    featureId = UUID.randomUUID()
  }

  def cleanup() {
    cache?.closeCache()
    System.clearProperty("dacha2.cache.all-updates")
  }

  Dacha2Cache makeCache(String implementation, boolean cacheAllUpdates = true) {
    if (!cacheAllUpdates) System.setProperty("dacha2.cache.all-updates", "false")
    def factory = new FeatureValuesFactoryImpl()
    return implementation == "new" ? new Dacha2NewCacheImpl(api, factory) : new Dacha2CacheImpl(api, factory)
  }

  CacheServiceAccount serviceAccount(long version, String server = serverKey, List<UUID> envs = [envId]) {
    return new CacheServiceAccount().id(saId).version(version)
      .apiKeyServerSide(server).apiKeyClientSide(clientKey)
      .permissions(envs.collect { new CacheServiceAccountPermission().environmentId(it).permissions([RoleType.READ]) })
  }

  Dacha2ServiceAccount fromMr(CacheServiceAccount sa) {
    return new Dacha2ServiceAccount().serviceAccount(sa)
  }

  PublishServiceAccount saEvent(PublishAction action, CacheServiceAccount sa) {
    return new PublishServiceAccount().action(action).serviceAccount(sa)
  }

  PublishServiceAccount saDeleteEvent() { // as MR sends it: only the id
    return saEvent(PublishAction.DELETE, new CacheServiceAccount().id(saId).version(Long.MAX_VALUE)
      .apiKeyServerSide("").apiKeyClientSide("").permissions([]))
  }

  CacheEnvironmentFeature feature(long featureVersion, Long valueVersion, String value) {
    def f = new CacheEnvironmentFeature().feature(new CacheFeature().id(featureId).key("chago").version(featureVersion))
    if (valueVersion != null) {
      f.value(new CacheFeatureValue().id(featureId).key("chago").version(valueVersion).value(value))
    }
    return f
  }

  PublishEnvironment environment(PublishAction action, long version, List<CacheEnvironmentFeature> features) {
    return new PublishEnvironment().action(action)
      .environment(new CacheEnvironment().id(envId).version(version)).featureValues(features)
  }

  Dacha2Environment fromMr(long version, List<CacheEnvironmentFeature> features) {
    return new Dacha2Environment().env(environment(PublishAction.CREATE, version, features))
  }

  PublishFeatureValue featureEvent(PublishAction action, CacheEnvironmentFeature f) {
    return new PublishFeatureValue().action(action).environmentId(envId).feature(f)
  }

  /** what is served for the feature, or null if the feature isn't there; "denied" if nothing is served */
  def served(String apiKey = serverKey) {
    def collection = cache.getFeatureCollection(envId, apiKey, true)
    if (collection == null) return "denied"
    return collection.features.features.find { it.feature.id == featureId }?.value?.value
  }

  void evict(String cacheName) {
    cache."$cacheName".invalidateAll()
  }

  // ---------------------------------------------------------------- environments

  def "an older environment arriving after a newer one does not replace it"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
      api.getEnvironment(envId, _) >> fromMr(2, [feature(1, 1, "lingling")])
      served() == "lingling"
    when:
      cache.updateEnvironment(environment(PublishAction.UPDATE, 3, [feature(1, 2, "orm")]))
      cache.updateEnvironment(environment(PublishAction.UPDATE, 2, [feature(1, 1, "lingling")]))
    then:
      served() == "orm"
    where:
      implementation << ["new", "guava"]
  }

  def "an older environment arriving after a newer one that has left the cache is not cached: MR is asked"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when: "the newer one is cached, and then evicted"
      cache.updateEnvironment(environment(PublishAction.UPDATE, 3, [feature(1, 2, "orm")]))
      evict("environmentCache")
    and: "an older one arrives"
      cache.updateEnvironment(environment(PublishAction.UPDATE, 2, [feature(1, 1, "lingling")]))
      def result = served()
    then:
      result == "orm"
      1 * api.getEnvironment(envId, _) >> fromMr(3, [feature(1, 2, "orm")])
    where:
      implementation << ["new", "guava"]
  }

  def "a create arriving after an update of the environment does not replace it"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when:
      cache.updateEnvironment(environment(PublishAction.UPDATE, 2, [feature(1, 2, "orm")]))
      cache.updateEnvironment(environment(PublishAction.CREATE, 1, [feature(1, 1, "lingling")]))
      def result = served()
    then:
      result == "orm"
      0 * api.getEnvironment(_, _)
    where:
      implementation << ["new", "guava"]
  }

  def "an environment deleted while it is being loaded from MR is not served"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when: "the delete arrives while MR is being asked (on another thread, as it would)"
      def result = served()
    then:
      result == "denied"
      1 * api.getEnvironment(envId, _) >> {
        def deleting = Thread.start {
          cache.updateEnvironment(environment(PublishAction.DELETE, Long.MAX_VALUE, []))
        }
        deleting.join(500) // the Caffeine cache makes the delete wait for the load
        fromMr(1, [feature(1, 1, "lingling")])
      }
    and: "it stays deleted"
      served() == "denied"
    where:
      implementation << ["new", "guava"]
  }

  // ---------------------------------------------------------------- features

  def "a feature change arriving while the environment is being loaded from MR is not lost"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when:
      def result = served()
    then: "MR is read before the change, and the change arrives before the load finishes"
      1 * api.getEnvironment(envId, _) >> {
        cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 2, "orm")))
        fromMr(1, [feature(1, 1, "lingling")])
      }
      result == "orm"
    where:
      implementation << ["new", "guava"]
  }

  def "a feature deleted while the environment is being loaded from MR is not served"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when:
      def result = served()
    then:
      1 * api.getEnvironment(envId, _) >> {
        cache.updateFeature(featureEvent(PublishAction.DELETE, feature(2, null, null)))
        fromMr(1, [feature(1, 1, "lingling")])
      }
      result == null
    where:
      implementation << ["new", "guava"]
  }

  def "a feature change for an uncached environment survives an older environment event caching it"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when: "the change arrives before the environment is cached, then an environment event read before it"
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 2, "orm")))
      cache.updateEnvironment(environment(PublishAction.UPDATE, 4, [feature(1, 1, "lingling")]))
      def result = served()
    then:
      result == "orm"
      0 * api.getEnvironment(_, _)
    where:
      implementation << ["new", "guava"]
  }

  def "a feature created while the environment wasn't cached survives an environment event read before it"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when:
      cache.updateFeature(featureEvent(PublishAction.CREATE, feature(1, 1, "kornaphat")))
      cache.updateEnvironment(environment(PublishAction.UPDATE, 4, []))
    then:
      served() == "kornaphat"
    where:
      implementation << ["new", "guava"]
  }

  def "a remembered update does not bring back a feature an environment event leaves out, as its delete may have been missed"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when: "the feature is changed, then deleted (a delete this Dacha never gets), then an environment event arrives"
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 2, "orm")))
      cache.updateEnvironment(environment(PublishAction.UPDATE, 4, []))
    then:
      served() == null
      0 * api.getEnvironment(_, _)
    where:
      implementation << ["new", "guava"]
  }

  def "a remembered update does not bring back a feature the environment from MR leaves out"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when: "the feature is changed while the environment isn't cached, then deleted (a delete this Dacha never gets)"
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 2, "orm")))
      def result = served()
    then: "MR, read after the change, knows best"
      1 * api.getEnvironment(envId, _) >> fromMr(1, [])
      result == null
    where:
      implementation << ["new", "guava"]
  }

  def "a feature created while the environment is being loaded from MR is served"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
    when:
      def result = served()
    then: "MR is read before the feature existed, and its CREATE arrives before the load finishes"
      1 * api.getEnvironment(envId, _) >> {
        cache.updateFeature(featureEvent(action, feature(1, 1, "fiona")))
        fromMr(1, [])
      }
      result == "fiona"
    where:
      implementation | action
      "new"          | PublishAction.CREATE
      "guava"        | PublishAction.CREATE
      "new"          | PublishAction.UPDATE
      "guava"        | PublishAction.UPDATE
  }

  def "a feature event applied to an up to date environment is not replayed on the next read"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
      served() == "lingling"
    when:
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 2, "orm")))
      def ef = cache.environmentCache.getIfPresent(envId)
    then: "it has already caught up with the event it was just given"
      ef.appliedFeatureEvents == cache.recentEvents.latestFeatureEvent(envId)
      ef.appliedFeatureEvents > 0
      served() == "orm"
    where:
      implementation << ["new", "guava"]
  }

  def "a late delete of a feature that has since been brought back does not remove it"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
      api.getEnvironment(envId, _) >> fromMr(1, [])
      served() == null
    when: "it is brought back (unarchived, version 4) and the delete from version 3 arrives after"
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(4, 2, "sirilak")))
      def before = served()
      cache.updateFeature(featureEvent(PublishAction.DELETE, feature(3, null, null)))
    then:
      before == "sirilak"
      served() == "sirilak"
    where:
      implementation << ["new", "guava"]
  }

  def "a late delete does not let an event from before a later delete bring the feature back"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
      api.getEnvironment(envId, _) >> fromMr(1, [feature(5, 1, "kwong")])
      served() == "kwong"
    when: "deleted at 3, brought back at 4, deleted at 5 - the delete at 5 first, then the others late"
      cache.updateFeature(featureEvent(PublishAction.DELETE, feature(5, null, null)))
      cache.updateFeature(featureEvent(PublishAction.DELETE, feature(3, null, null)))
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(4, 2, "sethratanapong")))
    then:
      served() == null
    where:
      implementation << ["new", "guava"]
  }

  def "an older feature value arriving after a newer one, or the same one twice, changes nothing"() {
    given:
      cache = makeCache(implementation)
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
      served()
    when:
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 3, "orm")))
      def etag = cache.getFeatureCollection(envId, serverKey, true).features.etag
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 2, "kwong")))
      cache.updateFeature(featureEvent(PublishAction.UPDATE, feature(1, 3, "orm")))
    then:
      served() == "orm"
      cache.getFeatureCollection(envId, serverKey, true).features.etag == etag
    where:
      implementation << ["new", "guava"]
  }

  // ---------------------------------------------------------------- service accounts

  def "an older service account arriving after a newer one that has left both caches is not cached"() {
    given:
      cache = makeCache(implementation)
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
    when: "the newer version (the server key reset) is cached, then evicted from both caches"
      cache.updateServiceAccount(saEvent(PublishAction.UPDATE, serviceAccount(3, newServerKey)))
      evict("serviceAccountApiKeyCache")
      evict("serviceAccountCache")
    and: "the older version, with the old key, arrives"
      cache.updateServiceAccount(saEvent(PublishAction.UPDATE, serviceAccount(2, serverKey)))
      def result = served(serverKey)
    then: "the old key isn't cached: MR is asked, and says no"
      result == "denied"
      1 * api.getServiceAccount(serverKey, _) >> { throw new NotFoundException() }
    where:
      implementation << ["new", "guava"]
  }

  def "an older service account arriving after a newer one that left serviceAccountCache neither revives an old key nor old permissions"() {
    given:
      cache = makeCache(implementation)
      def otherEnv = UUID.randomUUID()
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
      api.getServiceAccount(newServerKey, _) >> fromMr(serviceAccount(3, newServerKey, [envId]))
      served(newServerKey) == "lingling"
    when:
      evict("serviceAccountCache")
      cache.updateServiceAccount(saEvent(PublishAction.UPDATE, serviceAccount(2, serverKey, [otherEnv])))
      def results = [served(newServerKey), served(clientKey), served(serverKey)]
    then: "the newer version's keys keep its permissions, and the old key is not taken from the older version"
      results == ["lingling", "lingling", "denied"]
      1 * api.getServiceAccount(serverKey, _) >> { throw new NotFoundException() }
    where:
      implementation << ["new", "guava"]
  }

  def "a service account deleted while it is being loaded from MR is not served"() {
    given:
      cache = makeCache(implementation)
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
    when:
      def result = served()
    then:
      1 * api.getServiceAccount(serverKey, _) >> {
        cache.updateServiceAccount(saDeleteEvent())
        fromMr(serviceAccount(1))
      }
      result == "denied"
    and:
      served() == "denied"
      served(clientKey) == "denied"
    where:
      implementation << ["new", "guava"]
  }

  def "a key reset while the service account is being loaded by the old key from MR stops the old key"() {
    given:
      cache = makeCache(implementation, false)
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
    when:
      def result = served(serverKey)
    then:
      1 * api.getServiceAccount(serverKey, _) >> {
        cache.updateServiceAccount(saEvent(PublishAction.UPDATE, serviceAccount(2, newServerKey)))
        fromMr(serviceAccount(1, serverKey))
      }
      result == "denied"
    and:
      served(serverKey) == "denied"
    where:
      implementation << ["new", "guava"]
  }

  def "permissions worked out from an older service account while it was replaced are not used"() {
    given:
      cache = makeCache(implementation)
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
      api.getServiceAccount(serverKey, _) >> fromMr(serviceAccount(1))
      served() == "lingling"
      def stale = cache.permsCache.getIfPresent("$envId/$serverKey".toString())
    when: "it loses the environment, and permissions from the older version are left behind by a read in progress"
      cache.updateServiceAccount(saEvent(PublishAction.UPDATE, serviceAccount(2, serverKey, [])))
      cache.permsCache.put("$envId/$serverKey".toString(), stale)
    then:
      stale != null
      served() == "denied"
    where:
      implementation << ["new", "guava"]
  }

  def "a duplicate or older service account event changes nothing"() {
    given:
      cache = makeCache(implementation)
      api.getEnvironment(envId, _) >> fromMr(1, [feature(1, 1, "lingling")])
      api.getServiceAccount(newServerKey, _) >> fromMr(serviceAccount(3, newServerKey))
      served(newServerKey)
    when:
      cache.updateServiceAccount(saEvent(PublishAction.UPDATE, serviceAccount(3, newServerKey)))
      cache.updateServiceAccount(saEvent(PublishAction.UPDATE, serviceAccount(2, serverKey)))
      def results = [served(newServerKey), served(serverKey)]
    then:
      results == ["lingling", "denied"]
      1 * api.getServiceAccount(serverKey, _) >> { throw new NotFoundException() }
    where:
      implementation << ["new", "guava"]
  }
}
