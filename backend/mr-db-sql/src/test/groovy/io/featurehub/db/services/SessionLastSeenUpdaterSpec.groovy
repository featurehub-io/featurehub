package io.featurehub.db.services

import io.featurehub.db.api.DBLoginSession
import io.featurehub.db.model.query.QDbLogin
import io.featurehub.mr.model.Person
import groovy.transform.CompileStatic
import org.apache.commons.lang3.RandomStringUtils
import spock.lang.Shared
import spock.lang.Unroll

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class SessionLastSeenUpdaterSpec extends BaseSpec {
  @Shared AuthenticationSqlApi auth
  @Shared PersonSqlApi personApi
  @Shared Person person

  Instant now
  Clock clock
  SessionLastSeenUpdater updater

  def setupSpec() {
    baseSetupSpec()
    auth = new AuthenticationSqlApi(convertUtils)
    personApi = new PersonSqlApi(database, convertUtils, archiveStrategy, Mock(InternalGroupSqlApi))
    def email = "lingling-${RandomStringUtils.randomAlphabetic(8)}@kwongpastry.example".toLowerCase()
    personApi.create(email, "Lingling Kwong", null)
    person = auth.register("Lingling Kwong", email, "always-wonder", null)
  }

  def setup() {
    now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
    clock = Clock.fixed(now, ZoneOffset.UTC)
    updater = new SessionLastSeenUpdater(Duration.ofSeconds(60), clock)
    auth.lastSeenUpdater = updater
  }

  def cleanup() {
    auth.lastSeenUpdater = new SessionLastSeenUpdater()
  }

  private String session(Instant lastSeen) {
    def token = RandomStringUtils.randomAlphanumeric(36)
    auth.createSession(new DBLoginSession(person, token, lastSeen))
    return token
  }

  // query beans are only enhanced for statically compiled code
  @CompileStatic
  private static Instant storedLastSeen(String token) {
    return new QDbLogin().token.eq(token).findOne().lastSeen.truncatedTo(ChronoUnit.MILLIS)
  }

  @Unroll
  def "a session last seen #ago ago is due: #due"() {
    expect:
      updater.isDue(ago == null ? null : now.minus(ago), now) == due
    where:
      ago                    || due
      null                   || true
      Duration.ofSeconds(1)  || false
      Duration.ofSeconds(59) || false
      Duration.ofSeconds(60) || false   // exactly the interval is not older than it
      Duration.ofSeconds(61) || true
      Duration.ofDays(3)     || true
  }

  def "finding a session seen within the interval does not write its last seen time"() {
    given:
      def lastSeen = now.minusSeconds(10)
      def token = session(lastSeen)
    when:
      def found = auth.findSession(token)
    then:
      found.lastSeen.truncatedTo(ChronoUnit.MILLIS) == lastSeen
      storedLastSeen(token) == lastSeen
  }

  def "finding a session not seen for longer than the interval writes now, and returns when it was last seen"() {
    given:
      def lastSeen = now.minus(5, ChronoUnit.MINUTES)
      def token = session(lastSeen)
    when:
      def found = auth.findSession(token)
    then:
      found.lastSeen.truncatedTo(ChronoUnit.MILLIS) == lastSeen
      storedLastSeen(token) == now
  }

  def "a busy session is written once per interval, however many requests it makes"() {
    given:
      def token = session(now.minus(5, ChronoUnit.MINUTES))
      def writes = 0
    when: "it makes requests every 5 seconds for 3 minutes"
      (0..36).each { i ->
        def at = now.plusSeconds(i * 5)
        updater = new SessionLastSeenUpdater(Duration.ofSeconds(60), Clock.fixed(at, ZoneOffset.UTC))
        if (updater.seen(token, storedLastSeen(token))) {
          writes++
        }
      }
    then: "it is written at the start, and then once each time the last write is over a minute old"
      writes == 3
      storedLastSeen(token) == now.plusSeconds(130)
  }

  def "when another instance has already written last seen, a stale read does not write it again"() {
    given: "a session that another instance has just seen"
      def token = session(now.minusSeconds(5))
    when: "this instance read it before that write, when it was 5 minutes old"
      def wrote = updater.seen(token, now.minus(5, ChronoUnit.MINUTES))
    then:
      !wrote
      storedLastSeen(token) == now.minusSeconds(5)
  }

  def "last seen never moves backwards, even when writing on every request"() {
    given: "a session last seen by an instance whose clock is ahead"
      def ahead = now.plusSeconds(30)
      def token = session(ahead)
      def everyRequest = new SessionLastSeenUpdater(Duration.ZERO, clock)
    when:
      def wrote = everyRequest.seen(token, null)
    then:
      !wrote
      storedLastSeen(token) == ahead
  }

  def "with an interval of 0 every request writes"() {
    given:
      def token = session(now.minusMillis(1))
      def everyRequest = new SessionLastSeenUpdater(Duration.ZERO, clock)
    expect:
      everyRequest.seen(token, now.minusMillis(1))
      storedLastSeen(token) == now
  }

  def "a session that does not exist is not written"() {
    expect:
      !updater.seen("no-such-token-${RandomStringUtils.randomAlphanumeric(10)}", null)
  }

  def "the interval comes from auth.session.last-seen-update-seconds, 60 seconds by default"() {
    expect:
      new SessionLastSeenUpdater().interval == Duration.ofSeconds(60)
    when:
      System.setProperty("auth.session.last-seen-update-seconds", "300")
      def configured = new SessionLastSeenUpdater()
    then:
      configured.interval == Duration.ofSeconds(300)
    cleanup:
      System.clearProperty("auth.session.last-seen-update-seconds")
  }

  def "a negative interval is rejected"() {
    when:
      System.setProperty("auth.session.last-seen-update-seconds", "-1")
      new SessionLastSeenUpdater()
    then:
      thrown(IllegalArgumentException)
    cleanup:
      System.clearProperty("auth.session.last-seen-update-seconds")
  }
}
