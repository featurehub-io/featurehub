package io.featurehub.dacha2

import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.CacheFeature
import io.featurehub.dacha.model.CacheFeatureValue
import io.featurehub.dacha.model.PublishEnvironment
import spock.lang.Specification

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

import java.util.concurrent.CompletableFuture

class EnvironmentFeaturesSpec extends Specification {
  def "multi-threaded access to EnvironmentFeatures does not trigger a concurrent modification exception"() {
    given: "we have an environment features object with no data"
      def env = new EnvironmentFeatures(new PublishEnvironment().featureValues([]))
    and: "we have 20 threads"
      def futures = (1..20).collect { new FeatureHolderThread(env,
        new CacheEnvironmentFeature().feature(new CacheFeature().version(1).id(UUID.randomUUID()))) }
    when: "we update with 20 threads"
      futures.each { it.start() }
    and: "we wait for them to finish"
      futures.each { it.future.join() }
    then:
      1 == 1
  }

  def "MD5 etag test"() {
    given:
      def env = [
            new CacheEnvironmentFeature()
              .feature(new CacheFeature().id(UUID.fromString('9cd1a3ef-d06e-4292-95d4-86ec02a3fd5b')).version(1))
              .value(new CacheFeatureValue().id(UUID.fromString('ff550b40-04af-477e-86fb-5bfb30f378fa')).version(16)),
            new CacheEnvironmentFeature()
              .feature(new CacheFeature().id(UUID.fromString('76b612ae-a782-4780-aeaa-597870a8c3ea')).version(12))
              .value(new CacheFeatureValue().id(UUID.fromString('2002b94a-7624-4894-8dfa-56b408c61832')).version(1)),
            new CacheEnvironmentFeature()
              .feature(new CacheFeature().id(UUID.fromString('95f6c09a-20e7-41e2-9014-1421682b71b1')).version(7))
              .value(new CacheFeatureValue().id(UUID.fromString('91c424b1-79ea-41e1-af5d-df876e1209eb')).version(4)),

          ]
    when: "i calculate the etag"
      def etag = EnvironmentFeatures.@Companion.etagCalculator(env, 'none')
    then:
      etag == "5e3eafc18a57bba2080e6ce87b059b78"
    when: "i change the version of the first item to 17 the MD5 changes"
      env[0].value.version(17)
      etag = EnvironmentFeatures.@Companion.etagCalculator(env, 'none')
    then:
      etag != "5e3eafc18a57bba2080e6ce87b059b78"
  }

  static final Instant LING = Instant.parse("2026-12-10T01:00:00Z")

  static Clock at(long seconds) { Clock.fixed(LING.plusSeconds(seconds), ZoneOffset.UTC) }

  static CacheEnvironmentFeature feature(UUID id, String key) {
    new CacheEnvironmentFeature().feature(new CacheFeature().id(id).key(key).version(1))
  }

  static PublishEnvironment list(int version, CacheEnvironmentFeature... features) {
    new PublishEnvironment().environment(new io.featurehub.dacha.model.CacheEnvironment().id(UUID.randomUUID()).version(version))
      .featureValues(features.collect { new CacheEnvironmentFeature().feature(it.feature).value(it.value) })
  }

  def "a feature created after the environment list was read survives a newer list without it, within the window"() {
    given: "an environment with orm, then kwong created by a feature event"
      def ormId = UUID.randomUUID()
      def kwongId = UUID.randomUUID()
      def previous = new EnvironmentFeatures(list(1, feature(ormId, "orm")), at(0))
      previous.setFeature(feature(kwongId, "kwong"))
    when: "a newer list, read before kwong existed, replaces it after some seconds"
      def replacement = new EnvironmentFeatures(list(2, feature(ormId, "orm")), at(seconds))
      def etagBefore = replacement.etag
      replacement.keepNewerFeaturesFrom(previous)
    then:
      (replacement.get(kwongId) != null) == kept
      replacement.features*.feature*.key.sort() == (kept ? ["kwong", "orm"] : ["orm"])
      replacement.environment.featureValues*.feature*.key.sort() == (kept ? ["kwong", "orm"] : ["orm"])
      (replacement.etag != etagBefore) == kept
    where:
      seconds                                            || kept
      0                                                  || true
      EnvironmentFeatures.newFeatureWindowSeconds        || true
      EnvironmentFeatures.newFeatureWindowSeconds + 1    || false
  }

  def "a kept feature keeps when it was added, so a later list after the window drops it"() {
    given:
      def ormId = UUID.randomUUID()
      def kwongId = UUID.randomUUID()
      def previous = new EnvironmentFeatures(list(1, feature(ormId, "orm")), at(0))
      previous.setFeature(feature(kwongId, "kwong"))
      def second = new EnvironmentFeatures(list(2, feature(ormId, "orm")), at(10))
      second.keepNewerFeaturesFrom(previous)
    when: "another list without it arrives after the window from when kwong was first added"
      def third = new EnvironmentFeatures(list(3, feature(ormId, "orm")), at(EnvironmentFeatures.newFeatureWindowSeconds + 1))
      third.keepNewerFeaturesFrom(second)
    then:
      second.get(kwongId) != null
      third.get(kwongId) == null
  }

  def "a list that includes the feature makes it a list feature, so a later list without it removes it"() {
    given:
      def ormId = UUID.randomUUID()
      def kwongId = UUID.randomUUID()
      def previous = new EnvironmentFeatures(list(1, feature(ormId, "orm")), at(0))
      previous.setFeature(feature(kwongId, "kwong"))
      def withKwong = new EnvironmentFeatures(list(2, feature(ormId, "orm"), feature(kwongId, "kwong")), at(1))
      withKwong.keepNewerFeaturesFrom(previous)
    when: "it is deleted in MR and a newer list without it arrives, even straight away"
      def withoutKwong = new EnvironmentFeatures(list(3, feature(ormId, "orm")), at(2))
      withoutKwong.keepNewerFeaturesFrom(withKwong)
    then:
      withoutKwong.get(kwongId) == null
  }

  def "a feature from the previous list that a newer list leaves out is removed"() {
    given:
      def ormId = UUID.randomUUID()
      def lingId = UUID.randomUUID()
      def previous = new EnvironmentFeatures(list(1, feature(ormId, "orm"), feature(lingId, "ling")), at(0))
    when:
      def replacement = new EnvironmentFeatures(list(2, feature(ormId, "orm")), at(0))
      replacement.keepNewerFeaturesFrom(previous)
    then:
      replacement.get(lingId) == null
      replacement.get(ormId) != null
  }

  def "a feature added by an event and then deleted does not come back"() {
    given:
      def ormId = UUID.randomUUID()
      def kwongId = UUID.randomUUID()
      def previous = new EnvironmentFeatures(list(1, feature(ormId, "orm")), at(0))
      previous.setFeature(feature(kwongId, "kwong"))
      previous.remove(kwongId)
    when:
      def replacement = new EnvironmentFeatures(list(2, feature(ormId, "orm")), at(1))
      replacement.keepNewerFeaturesFrom(previous)
    then:
      replacement.get(kwongId) == null
  }
}
