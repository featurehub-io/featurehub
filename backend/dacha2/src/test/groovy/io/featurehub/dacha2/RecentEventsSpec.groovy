package io.featurehub.dacha2

import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.CacheFeature
import io.featurehub.dacha.model.CacheFeatureValue
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishFeatureValue
import spock.lang.Specification

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class RecentEventsSpec extends Specification {
  static class MovableClock extends Clock {
    Instant now = Instant.parse("2026-12-11T00:00:00Z")

    @Override ZoneId getZone() { ZoneOffset.UTC }
    @Override Clock withZone(ZoneId zone) { this }
    @Override Instant instant() { now }

    void advanceSeconds(long seconds) { now = now.plusSeconds(seconds) }
  }

  MovableClock clock
  RecentEvents events
  UUID envId

  def setup() {
    clock = new MovableClock()
    events = new RecentEvents(300, 60, clock)
    envId = UUID.randomUUID()
  }

  PublishFeatureValue featureEvent(PublishAction action, UUID featureId, String key, long version, String value) {
    return new PublishFeatureValue().action(action).environmentId(envId).feature(new CacheEnvironmentFeature()
      .feature(new CacheFeature().id(featureId).key(key).version(1))
      .value(new CacheFeatureValue().id(featureId).key(key).version(version).value(value)))
  }

  def "a busy environment's recent events are kept for the window from when each arrived, not from its first"() {
    given:
      def chago = UUID.randomUUID()
      def tofu = UUID.randomUUID()
    when: "one feature changes at the start, another just before the window ends"
      events.featureEvent(featureEvent(PublishAction.UPDATE, chago, "chago", 1, "lingling"))
      clock.advanceSeconds(299)
      events.featureEvent(featureEvent(PublishAction.UPDATE, tofu, "tofu", 1, "orm"))
      clock.advanceSeconds(2)
      def after = events.featureEventsAfter(envId, 0)
      def remembered = after.first
      def last = after.second
    then: "the first has expired, the recent one has not"
      remembered*.event*.feature*.feature*.key == ["tofu"]
      last == 2
      events.latestFeatureEvent(envId) == 2
  }

  def "an environment's events are all forgotten once the window has passed since the last of them"() {
    given:
      events.featureEvent(featureEvent(PublishAction.UPDATE, UUID.randomUUID(), "juad", 1, "fwend"))
    when:
      clock.advanceSeconds(301)
    then:
      events.featureEventsAfter(envId, 0).first.isEmpty()
      events.latestFeatureEvent(envId) == 0
  }

  def "an event says whether its feature was created within the new-feature window"() {
    given:
      def created = UUID.randomUUID()
      def updated = UUID.randomUUID()
      events.featureEvent(featureEvent(PublishAction.CREATE, created, "char-siu", 1, "isaan"))
      events.featureEvent(featureEvent(PublishAction.UPDATE, updated, "uni", 1, "khon kaen"))
    when:
      def recent = events.featureEventsAfter(envId, 0).first.collectEntries { [it.event.feature.feature.key, it.recentlyCreated] }
      clock.advanceSeconds(61)
      def later = events.featureEventsAfter(envId, 0).first.collectEntries { [it.event.feature.feature.key, it.recentlyCreated] }
    then:
      recent == ["char-siu": true, "uni": false]
      later == ["char-siu": false, "uni": false]
  }
}
