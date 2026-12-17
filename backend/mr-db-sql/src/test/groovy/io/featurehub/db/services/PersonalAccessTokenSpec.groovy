package io.featurehub.db.services

import groovy.transform.CompileStatic
import org.glassfish.hk2.api.IterableProvider
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPersonalAccessToken
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.PersonalAccessTokenScope
import io.featurehub.mr.model.UpdatedSystemConfig
import io.featurehub.systemcfg.PersonalAccessTokenConfig

import spock.lang.Unroll

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class PersonalAccessTokenSpec extends Base2Spec {
  PersonalAccessTokenSqlApi api
  Instant now

  def setup() {
    now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
    api = new PersonalAccessTokenSqlApi(convertUtils)
    api.clock = Clock.fixed(now, ZoneOffset.UTC)
  }

  // query beans are only enhanced for statically compiled code
  @CompileStatic
  static DbPersonalAccessToken stored(UUID id) {
    return new QDbPersonalAccessToken().id.eq(id).findOne()
  }

  DbPerson personInNoGroup(PersonType type = PersonType.PERSON) {
    def person = new DbPerson.Builder()
      .email("kornaphat-${ranName()}@omuandco.example".toLowerCase())
      .name("Orm Kornaphat")
      .personType(type)
      .build()
    db.save(person)
    return person
  }

  def "a new token is returned once with its value, and only its hash is stored"() {
    when:
      def created = api.create(superuser, "  chago laptop  ", PersonalAccessTokenScope.READ, null)
      def row = stored(created.id)
    then:
      AccessTokenFormat.INSTANCE.isWellFormed(created.token, AccessTokenKind.PERSONAL)
      created.name == "chago laptop"
      created.scope == PersonalAccessTokenScope.READ
      created.hint == AccessTokenFormat.INSTANCE.hint(created.token)
      row.tokenHash == AccessTokenFormat.INSTANCE.hash(created.token)
      row.tokenHash != created.token
      row.organization.id == org.id
      !row.legacy
    and: "it expires in a month by default"
      row.whenExpires == now.plus(Duration.ofDays(30))
  }

  def "the value is never listed"() {
    given:
      api.create(superuser, "fiona", PersonalAccessTokenScope.FULL, null)
    when:
      def tokens = api.list(superuser, null, false)
    then:
      tokens*.name.contains("fiona")
      !tokens.any { it.hasProperty('token') }
  }

  def "an active token is found by its value and records when it was used"() {
    given:
      def created = api.create(superuser, "uni", PersonalAccessTokenScope.FULL, null)
    when:
      def found = api.findActive(created.token, "203.0.113.9")
    then:
      found.id == created.id
      found.person.id.id == superuser
      found.scope == PersonalAccessTokenScope.FULL
      found.organisationId == org.id
      found.ownerInAnyGroup
      stored(created.id).whenLastUsed == now
      stored(created.id).lastUsedIp == "203.0.113.9"
  }

  def "a token's last use is written at most once a minute"() {
    given:
      def created = api.create(superuser, "tofu", PersonalAccessTokenScope.READ, null)
      api.findActive(created.token, "203.0.113.1")
    when: "it is used again 30 seconds later"
      api.clock = Clock.fixed(now.plusSeconds(30), ZoneOffset.UTC)
      api.findActive(created.token, "203.0.113.2")
    then:
      stored(created.id).whenLastUsed == now
      stored(created.id).lastUsedIp == "203.0.113.1"
    when: "and again two minutes later"
      api.clock = Clock.fixed(now.plusSeconds(120), ZoneOffset.UTC)
      api.findActive(created.token, "203.0.113.3")
    then:
      stored(created.id).whenLastUsed == now.plusSeconds(120)
      stored(created.id).lastUsedIp == "203.0.113.3"
  }

  def "an unknown, revoked or expired token is not found"() {
    given:
      def revoked = api.create(superuser, "char-siu", PersonalAccessTokenScope.FULL, null)
      api.revoke(superuser, revoked.id, superuser)
      def expiring = api.create(superuser, "juad", PersonalAccessTokenScope.FULL, now.plusSeconds(60))
    when:
      api.clock = Clock.fixed(now.plusSeconds(61), ZoneOffset.UTC)
    then:
      api.findActive(AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL), null) == null
      api.findActive(revoked.token, null) == null
      api.findActive(expiring.token, null) == null
      stored(revoked.id).whoRevoked == superuser
  }

  def "an archived person's tokens are revoked and no longer found"() {
    given:
      def person = personInNoGroup()
      def token = new DbPersonalAccessToken()
      token.id = UUID.randomUUID()
      token.person = person
      token.organization = findOrganization()
      token.name = "abu chicken kwong"
      def value = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
      token.tokenHash = AccessTokenFormat.INSTANCE.hash(value)
      token.tokenHint = AccessTokenFormat.INSTANCE.hint(value)
      token.scopes = 'full'
      token.whenExpires = now.plus(Duration.ofDays(1))
      db.save(token)
    when:
      archiveStrategy.archivePerson(person)
    then:
      api.findActive(value, null) == null
      stored(token.id).whenRevoked != null
  }

  def "archiving a person leaves their expired tokens' history as it was"() {
    given: "a token of theirs that expired yesterday, and one still active"
      def person = personInNoGroup()
      def expired = archiveToken(person, "char-siu", Instant.now().minus(Duration.ofDays(1)))
      def active = archiveToken(person, "tofu", Instant.now().plus(Duration.ofDays(1)))
    when:
      archiveStrategy.archivePerson(person)
    then:
      stored(expired.id).whenRevoked == null
      stored(active.id).whenRevoked != null
  }

  private DbPersonalAccessToken archiveToken(DbPerson person, String name, Instant expires) {
    return archiveToken(person, name, expires, 'full').row
  }

  private Map archiveToken(DbPerson person, String name, Instant expires, String scopes) {
    def token = new DbPersonalAccessToken()
    token.id = UUID.randomUUID()
    token.person = person
    token.organization = findOrganization()
    token.name = name
    def value = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
    token.tokenHash = AccessTokenFormat.INSTANCE.hash(value)
    token.tokenHint = AccessTokenFormat.INSTANCE.hint(value)
    token.scopes = scopes
    token.whenExpires = expires
    db.save(token)
    return [row: token, value: value]
  }

  def "a token's scopes are stored as plain lower-case text"() {
    when:
      def read = api.create(superuser, "omu read", PersonalAccessTokenScope.READ, null)
      def full = api.create(superuser, "omu full", PersonalAccessTokenScope.FULL, null)
    then:
      stored(read.id).scopes == 'read'
      stored(full.id).scopes == 'full'
      api.findActive(full.token, null).scope == PersonalAccessTokenScope.FULL
  }

  @Unroll
  def "a token stored with scopes '#scopes' is #expected, ignoring any scope this version doesn't know"() {
    given: "a token written by a later version, or by hand"
      def token = archiveToken(dbSuperPerson, "always wonder ${ranName()}", now.plus(Duration.ofDays(1)), scopes)
    expect:
      api.findActive(token.value, null).scope == expected
      api.list(superuser, null, false).find { it.id == token.row.id }.scope == expected
    where:
      scopes                         | expected
      'read'                         | PersonalAccessTokenScope.READ
      'full'                         | PersonalAccessTokenScope.FULL
      'read features feature-values' | PersonalAccessTokenScope.READ
      'FULL group-members'           | PersonalAccessTokenScope.FULL
      'keep-silent'                  | PersonalAccessTokenScope.READ
      'read\tfull'                  | PersonalAccessTokenScope.FULL
      '  full\n'                    | PersonalAccessTokenScope.FULL
      'read,full'                    | PersonalAccessTokenScope.READ
  }

  def "a token owned by an SDK service account is never found"() {
    given:
      def sdk = personInNoGroup(PersonType.SDKSERVICEACCOUNT)
      def token = new DbPersonalAccessToken()
      token.id = UUID.randomUUID()
      token.person = sdk
      token.organization = findOrganization()
      token.name = "isaan"
      def value = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
      token.tokenHash = AccessTokenFormat.INSTANCE.hash(value)
      token.tokenHint = AccessTokenFormat.INSTANCE.hint(value)
      token.scopes = 'full'
      token.whenExpires = now.plus(Duration.ofDays(1))
      db.save(token)
    expect:
      api.findActive(value, null) == null
  }

  def "someone in no group can't create a token"() {
    given:
      def person = personInNoGroup()
    when:
      api.create(person.id, "khon kaen", PersonalAccessTokenScope.READ, null)
    then:
      thrown(PersonalAccessTokenApi.NoGroupsException)
      !api.isInAnyGroup(person.id)
      api.isInAnyGroup(superuser)
  }

  def "an expiry in the past or more than a year away is refused"() {
    when:
      api.create(superuser, "always wonder", PersonalAccessTokenScope.READ, expires)
    then:
      thrown(PersonalAccessTokenApi.InvalidExpiryException)
    where:
      expires << [Instant.now().minusSeconds(1), Instant.now().plus(Duration.ofDays(367))]
  }

  def "a year from now is allowed"() {
    when:
      def created = api.create(superuser, "keep silent", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(365)))
    then:
      stored(created.id).whenExpires == now.plus(Duration.ofDays(365))
  }

  def "a blank or overlong name is refused"() {
    when:
      api.create(superuser, name, PersonalAccessTokenScope.READ, null)
    then:
      thrown(PersonalAccessTokenApi.InvalidNameException)
    where:
      name << ["   ", "x" * 101]
  }

  def "the name of an active token can't be used again, but a revoked token's can"() {
    given:
      def first = api.create(superuser, "Fwend", PersonalAccessTokenScope.READ, null)
    when:
      api.create(superuser, "fwend", PersonalAccessTokenScope.READ, null)
    then:
      thrown(PersonalAccessTokenApi.NameInUseException)
    when:
      api.revoke(superuser, first.id, superuser)
      def second = api.create(superuser, "fwend", PersonalAccessTokenScope.READ, null)
    then:
      second.name == "fwend"
  }

  def "a person can't have more than the maximum number of active tokens"() {
    given:
      api.maxPerPerson = 2
      api.create(superuser, "one", PersonalAccessTokenScope.READ, null)
      api.create(superuser, "two", PersonalAccessTokenScope.READ, null)
    when:
      api.create(superuser, "three", PersonalAccessTokenScope.READ, null)
    then:
      thrown(PersonalAccessTokenApi.TooManyTokensException)
  }

  def "revoking someone else's token is reported as not found"() {
    given:
      def created = api.create(superuser, "omu", PersonalAccessTokenScope.READ, null)
      def other = personInNoGroup()
    expect:
      !api.revoke(other.id, created.id, other.id)
      api.revoke(superuser, created.id, superuser)
      api.revoke(superuser, created.id, superuser) // a second time changes nothing
  }

  def "revoking all of a person's tokens"() {
    given:
      api.create(superuser, "a", PersonalAccessTokenScope.READ, null)
      api.create(superuser, "b", PersonalAccessTokenScope.FULL, null)
    when:
      def count = api.revokeAll(superuser, null)
    then:
      count >= 2
      api.list(superuser, null, false).isEmpty()
      api.list(superuser, null, true).size() >= 2
  }

  def "listing tokens that expire soon, soonest first"() {
    given:
      api.create(superuser, "in 40 days", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(40)))
      api.create(superuser, "in 5 days", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(5)))
      api.create(superuser, "in 20 days", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(20)))
    when:
      def soon = api.list(superuser, 30, false)
      def all = api.list(superuser, null, false)
    then:
      soon*.name == ["in 5 days", "in 20 days"]
      all*.name.take(3) == ["in 5 days", "in 20 days", "in 40 days"]
  }

  def "the organisation's tokens are grouped by person"() {
    given:
      api.create(superuser, "pastry", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(3)))
      api.create(superuser, "sirilak", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(90)))
    when:
      def result = api.listOrganisation(7, 0, 20)
      def owner = result.people.find { it.person.id == superuser }
    then:
      owner.tokens*.name == ["pastry"]
      result.pagination.total >= 1
  }

  def "turning tokens off for the organisation stops new tokens"() {
    given:
      def cfg = new DbSystemConfig(PersonalAccessTokenConfig.cfg_enabled, org.id, dbSuperPerson)
      cfg.value = "false"
      db.save(cfg)
    when:
      api.create(superuser, "ling", PersonalAccessTokenScope.READ, null)
    then:
      thrown(PersonalAccessTokenApi.TokensDisabledException)
      !api.isEnabled(org.id)
  }

  def "the clean-up deletes tokens that ended more than the retention period ago, and keeps the rest"() {
    given: "a token revoked 91 days ago, one revoked 89 days ago, one expired 91 days ago and one still active"
      def revokedLongAgo = api.create(superuser, "always wonder", PersonalAccessTokenScope.READ, null)
      def revokedRecently = api.create(superuser, "keep silent", PersonalAccessTokenScope.READ, null)
      def expiredLongAgo = api.create(superuser, "juad", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(1)))
      def active = api.create(superuser, "uni", PersonalAccessTokenScope.FULL, null)
      api.clock = Clock.fixed(now.minus(Duration.ofDays(91)), ZoneOffset.UTC)
      api.revoke(superuser, revokedLongAgo.id, superuser)
      api.clock = Clock.fixed(now.minus(Duration.ofDays(89)), ZoneOffset.UTC)
      api.revoke(superuser, revokedRecently.id, superuser)
      endedAt(expiredLongAgo.id, now.minus(Duration.ofDays(91)))
    and:
      def cleanup = new PersonalAccessTokenCleanup(api)
      cleanup.clock = Clock.fixed(now, ZoneOffset.UTC)
    when:
      def deleted = cleanup.cleanUp()
    then:
      deleted >= 2
      stored(revokedLongAgo.id) == null
      stored(expiredLongAgo.id) == null
      stored(revokedRecently.id) != null
      stored(active.id) != null
  }

  def "the clean-up does nothing when the retention period is turned off"() {
    given:
      def token = api.create(superuser, "tofu", PersonalAccessTokenScope.READ, null)
      api.clock = Clock.fixed(now.minus(Duration.ofDays(400)), ZoneOffset.UTC)
      api.revoke(superuser, token.id, superuser)
      def cleanup = new PersonalAccessTokenCleanup(api)
      cleanup.retainDays = 0
    expect:
      cleanup.cleanUp() == 0
      stored(token.id) != null
  }

  @CompileStatic
  static void endedAt(UUID id, Instant when) {
    new QDbPersonalAccessToken().id.eq(id).asUpdate().set("whenExpires", when).update()
  }

  def "revoking all of a person's tokens leaves expired ones as they were"() {
    given:
      def active = api.create(superuser, "isaan", PersonalAccessTokenScope.READ, null)
      def expired = api.create(superuser, "khon kaen", PersonalAccessTokenScope.READ, now.plus(Duration.ofDays(1)))
      endedAt(expired.id, now.minus(Duration.ofDays(1)))
    when:
      api.revokeAll(superuser, superuser)
    then:
      stored(active.id).whenRevoked == now
      stored(expired.id).whenRevoked == null
  }

  def "a page far past the end is empty rather than wrapping round to the first"() {
    given:
      api.create(superuser, "omu", PersonalAccessTokenScope.READ, null)
    when:
      def result = api.listOrganisation(null, 1073741824, 4)
    then:
      result.people.isEmpty()
      result.pagination.total >= 1
  }

  def "a quoted false saved for the switch turns tokens off too"() {
    given:
      def cfg = new DbSystemConfig(PersonalAccessTokenConfig.cfg_enabled, org.id, dbSuperPerson)
      cfg.value = '"false"'
      db.save(cfg)
    expect:
      !api.isEnabled(org.id)
  }

  def "the switch only accepts true or false"() {
    given:
      def config = new PersonalAccessTokenConfig(tokenApis())
    expect:
      (config.presaveUpdateCheck([new UpdatedSystemConfig().key(PersonalAccessTokenConfig.cfg_enabled).value(value)],
        org.id) == null) == accepted
    where:
      value   || accepted
      false   || true
      true    || true
      null    || true
      "false" || false
      "off"   || false
      0       || false
  }

  def "an archived person can't be given a token"() {
    given:
      def person = personInNoGroup()
      person.whenArchived = java.time.LocalDateTime.now()
      db.save(person)
    when:
      api.create(person.id, "fwend", PersonalAccessTokenScope.READ, null)
    then:
      thrown(PersonalAccessTokenApi.NoGroupsException)
  }

  def "the expiry is checked again against the time once the owner's lock is held"() {
    given: "a clock that moves on between the first check and taking the lock"
      def times = [now, now.plusSeconds(5)].iterator()
      api.clock = new Clock() {
        java.time.ZoneId getZone() { ZoneOffset.UTC }
        Clock withZone(java.time.ZoneId zone) { this }
        Instant instant() { times.hasNext() ? times.next() : now.plusSeconds(5) }
      }
    when:
      api.create(superuser, "always wonder", PersonalAccessTokenScope.READ, now.plusSeconds(2))
    then:
      thrown(PersonalAccessTokenApi.InvalidExpiryException)
  }

  def "saving the switch makes this server read it again straight away"() {
    given: "tokens are on, and that is cached"
      def config = new PersonalAccessTokenConfig(tokenApis())
      assert api.isEnabled(org.id)
    and: "the switch is turned off"
      def cfg = new DbSystemConfig(PersonalAccessTokenConfig.cfg_enabled, org.id, dbSuperPerson)
      cfg.value = "false"
      db.save(cfg)
    when:
      config.configUpdateCheck([(PersonalAccessTokenConfig.cfg_enabled): null], org.id)
    then:
      !api.isEnabled(org.id)
  }

  IterableProvider<PersonalAccessTokenApi> tokenApis() {
    def provider = Stub(IterableProvider)
    provider.iterator() >> { [api].iterator() }
    return provider
  }

  def "tokens are on when the organisation hasn't set the switch"() {
    expect:
      api.isEnabled(org.id)
      api.isEnabled(null)
  }
}
