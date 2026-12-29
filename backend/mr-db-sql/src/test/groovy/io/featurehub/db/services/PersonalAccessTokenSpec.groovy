package io.featurehub.db.services

import io.featurehub.db.api.tokens.TokenScopes
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.jersey.config.CacheJsonMapper
import io.ebean.test.LoggedSql
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbGroupMemberKey

import groovy.transform.CompileStatic
import org.glassfish.hk2.api.IterableProvider
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPersonalAccessToken
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.mr.model.PersonType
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

  /** every page of the organisation's list, as a caller pages through it: other specs' people share the database */
  List everyone(Integer expiresWithinDays) {
    def people = []
    for (int page = 0; ; page++) {
      def result = api.listOrganisation(expiresWithinDays, page, 20)
      people.addAll(result.people)
      if ((page + 1) * 20 >= result.pagination.total) return people
    }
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
      def created = api.create(superuser, "  chago laptop  ", ['read'], null)
      def row = stored(created.id)
    then:
      AccessTokenFormat.INSTANCE.isWellFormed(created.token, AccessTokenKind.PERSONAL)
      created.name == "chago laptop"
      created.scopes == ['read']
      created.hint == AccessTokenFormat.INSTANCE.hint(created.token)
      row.tokenHash == AccessTokenFormat.INSTANCE.hash(created.token)
      row.tokenHash != created.token
      row.organization.id == org.id
      !row.legacy
    and: "it expires in a month by default"
      row.whenExpires == now.plus(Duration.ofDays(30))
  }

  @CompileStatic
  static void setEpochs(UUID orgId, long orgEpoch, UUID personId, long personEpoch) {
    new QDbOrganization().id.eq(orgId).asUpdate().set("revocationEpoch", orgEpoch).update()
    new QDbPerson().id.eq(personId).asUpdate().set("revocationEpoch", personEpoch).update()
  }

  def "a token keeps the revocation epochs its organisation and owner had when it was created"() {
    given:
      def before = api.create(superuser, "keep silent", ['read'], null)
    when: "revocations have since covered the organisation and the person"
      setEpochs(org.id, 7, superuser, 9)
      def after = api.create(superuser, "always wonder", ['read'], null)
    then:
      stored(before.id).orgEpoch == 0
      stored(before.id).memberEpoch == 0
      stored(after.id).orgEpoch == 7
      stored(after.id).memberEpoch == 9
    cleanup:
      setEpochs(org.id, 0, superuser, 0)
  }

  def "the organisation's row is locked while its epoch is read for a new token"() {
    when:
      List<String> sql
      LoggedSql.start()
      try {
        api.create(superuser, "char-siu", ['read'], null)
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      sql.any { it.contains('revocation_epoch') && it.contains('from fh_organization') && it.contains('for update') }
  }

  def "a new token locks the organisation, then its owner: the order SCIM's directory group changes take them in"() {
    when:
      List<String> sql
      LoggedSql.start()
      try {
        api.create(superuser, "juad", ['read'], null)
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      def organisation = sql.findIndexOf { it.contains('from fh_organization') && it.contains('for update') }
      def person = sql.findIndexOf { it.contains('from fh_person') && it.contains('for update') }
      organisation >= 0
      person > organisation
  }

  def "the expiry is checked against the time once the organisation's lock is held too, as that wait may be long"() {
    given: "a clock that leaves a mark in the SQL log each time it is read"
      api.clock = new Clock() {
        java.time.ZoneId getZone() { ZoneOffset.UTC }
        Clock withZone(java.time.ZoneId zone) { this }
        Instant instant() {
          db.sqlQuery("select 1 as clock_read").findOne()
          now
        }
      }
    when:
      List<String> sql
      LoggedSql.start()
      try {
        api.create(superuser, "keep silent", ['read'], now.plus(Duration.ofDays(1)))
      } finally {
        sql = LoggedSql.stop()
      }
      def orgLock = sql.findIndexOf { it.contains('from fh_organization') && it.contains('for update') }
    then: "the last read of the time, which the expiry is checked against, comes after the lock"
      orgLock >= 0
      sql.findLastIndexOf { it.contains('clock_read') } > orgLock
  }

  def "the value is never listed"() {
    given:
      api.create(superuser, "fiona", ['full'], null)
    when:
      def tokens = api.list(superuser, null, false)
    then:
      tokens*.name.contains("fiona")
      !tokens.any { it.hasProperty('token') }
  }

  def "an active token is found by its value and records when it was used"() {
    given:
      def created = api.create(superuser, "uni", ['full'], null)
    when:
      def found = api.findActive(created.token, "203.0.113.9")
    then:
      found.id == created.id
      found.person.id.id == superuser
      found.scopes == ['read', 'full'] as Set
      found.organisationId == org.id
      found.ownerInAnyGroup
      stored(created.id).whenLastUsed == now
      stored(created.id).lastUsedIp == "203.0.113.9"
  }

  def "checking a token is one statement, and it says whether the owner is in a live group"() {
    given: "the superuser's token (in the admin group), and tokens of people in no group and in only an archived group"
      def inGroup = api.create(superuser, "omu", ["full"], null)
      def noGroup = tokenValue(personInNoGroup(), "juad")
      def archivedOnly = personInNoGroup()
      def group = new DbGroup.Builder().name("kwong pastry ${ranName()}").owningOrganization(findOrganization()).whoCreated(dbSuperPerson).build()
      db.save(group)
      db.save(new DbGroupMember(new DbGroupMemberKey(archivedOnly.id, group.id)))
      group.whenArchived = java.time.LocalDateTime.now()
      db.save(group)
      def inArchived = tokenValue(archivedOnly, "fwend")
      api.findActive(inGroup.token, null) // records the use, so the timed check below makes no update
    when: "capture is stopped even if the lookup throws, as it is global and would go on recording the later tests' SQL"
      def foundInGroup
      List<String> sql
      LoggedSql.start()
      try {
        foundInGroup = api.findActive(inGroup.token, null)
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      sql.findAll { it.trim().toLowerCase().startsWith('select') || it.toLowerCase().contains('select ') }.size() == 1
      foundInGroup.ownerInAnyGroup
      !api.findActive(noGroup, null).ownerInAnyGroup
      !api.findActive(inArchived, null).ownerInAnyGroup
  }

  private String tokenValue(DbPerson person, String name) {
    def value = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
    def token = new DbPersonalAccessToken()
    token.id = UUID.randomUUID()
    token.person = person
    token.organization = findOrganization()
    token.name = name
    token.tokenHash = AccessTokenFormat.INSTANCE.hash(value)
    token.tokenHint = AccessTokenFormat.INSTANCE.hint(value)
    token.scopes = 'read'
    token.whenExpires = now.plus(Duration.ofDays(1))
    db.save(token)
    return value
  }

  def "a token's last use is written at most once a minute"() {
    given:
      def created = api.create(superuser, "tofu", ['read'], null)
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
      def revoked = api.create(superuser, "char-siu", ['full'], null)
      api.revoke(superuser, revoked.id, superuser)
      def expiring = api.create(superuser, "juad", ['full'], now.plusSeconds(60))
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

  def "an admin resetting someone's password revokes their active tokens, so they stay revoked once the person picks a new one"() {
    given: "a person with an active token, an expired one, and someone else's token"
      def person = personInNoGroup()
      def active = archiveToken(person, "kwong pastry", Instant.now().plus(Duration.ofDays(1)))
      def expired = archiveToken(person, "isaan", Instant.now().minus(Duration.ofDays(1)))
      def other = archiveToken(personInNoGroup(), "khon kaen", Instant.now().plus(Duration.ofDays(1)))
      def auth = new AuthenticationSqlApi(convertUtils)
    when: "an admin resets their password"
      auth.resetPassword(person.id, "temporary-ling", superuser, false)
    and: "they choose a new one"
      auth.replaceTemporaryPassword(person.id, "always-wonder-orm")
    then:
      stored(active.id).whenRevoked != null
      stored(active.id).whoRevoked == superuser
      stored(expired.id).whenRevoked == null
      stored(other.id).whenRevoked == null
  }

  def "the clean-up deletes a large backlog in batches"() {
    given: "2,500 tokens that ended long ago"
      def person = personInNoGroup()
      def longAgo = now.minus(Duration.ofDays(200))
      def tokens = (1..2500).collect { archiveToken(person, "ormkorn ${it}", longAgo, false) }
      db.saveAll(tokens)
    and: "a clean-up that counts each delete"
      def batches = []
      def counting = [deleteEndedBefore: { Instant before, int limit ->
        def n = api.deleteEndedBefore(before, limit)
        batches << n
        return n
      }] as PersonalAccessTokenApi
      def cleanup = new PersonalAccessTokenCleanup(counting)
      cleanup.clock = Clock.fixed(now, ZoneOffset.UTC)
    when:
      def deleted = cleanup.cleanUp()
    then:
      batches.take(3) == [1000, 1000, 500]
      deleted >= 2500
      tokens.every { stored(it.id) == null }
  }

  def "a batch size above 1000 is held to 1000, so a delete's IN list stays within every database's limit"() {
    given: "1,200 tokens that ended long ago, and a clean-up configured for batches of 5,000"
      def person = personInNoGroup()
      def longAgo = now.minus(Duration.ofDays(200))
      def tokens = (1..1200).collect { archiveToken(person, "chago ${it}", longAgo, false) }
      db.saveAll(tokens)
      def batches = []
      def counting = [deleteEndedBefore: { Instant before, int limit ->
        def n = api.deleteEndedBefore(before, limit)
        batches << [limit, n]
        return n
      }] as PersonalAccessTokenApi
      def cleanup = new PersonalAccessTokenCleanup(counting)
      cleanup.clock = Clock.fixed(now, ZoneOffset.UTC)
      cleanup.batchSize = 5000
    when:
      cleanup.cleanUp()
    then:
      batches.every { it[0] <= 1000 && it[1] <= 1000 }
      tokens.every { stored(it.id) == null }
    and: "the api holds a caller to it too"
      api.deleteEndedBefore(now, 5000) <= 1000
  }

  def "a clean-up that fails, even with an Error, doesn't throw, so the schedule keeps running"() {
    given:
      def failing = [deleteEndedBefore: { Instant before, int limit -> throw new StackOverflowError("tofu") }] as PersonalAccessTokenApi
      def cleanup = new PersonalAccessTokenCleanup(failing)
    when:
      def deleted = cleanup.cleanUp()
    then:
      noExceptionThrown()
      deleted == 0
  }

  private DbPersonalAccessToken archiveToken(DbPerson person, String name, Instant expires, boolean save = true) {
    return archiveToken(person, name, expires, 'full', save).row
  }

  private Map archiveToken(DbPerson person, String name, Instant expires, String scopes, boolean save = true) {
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
    if (save) {
      db.save(token)
    }
    return [row: token, value: value]
  }

  def "a token's scopes are stored as plain lower-case text, always with read, in the order they are offered"() {
    when:
      def read = api.create(superuser, "omu read", ['read'], null)
      def full = api.create(superuser, "omu full", ['FULL'], null)
      def features = api.create(superuser, "kwong pastry ci", ['feature-values', 'features'], null)
    then:
      stored(read.id).scopes == 'read'
      stored(full.id).scopes == 'read full'
      stored(features.id).scopes == 'read feature-values features'
      features.scopes == ['read', 'feature-values', 'features']
      api.findActive(full.token, null).scopes == ['read', 'full'] as Set
  }

  def "blank or null entries in the requested scopes are ignored rather than refused or failing"() {
    when:
      def created = api.create(superuser, "tofu", ['features', null, '', '  '], null)
    then:
      created.scopes == ['read', 'features']
      stored(created.id).scopes == 'read features'
  }

  def "an unknown scope can't be given to a token"() {
    when:
      api.create(superuser, "chago", ['read', 'service-accounts'], null)
    then:
      def e = thrown(PersonalAccessTokenApi.UnknownScopeException)
      e.message.contains('service-accounts')
  }

  def "a scope the organisation doesn't allow can't be given to a token, and read always can"() {
    given:
      allowScopes(['features'])
    when:
      api.create(superuser, "fiona", ['full'], null)
    then:
      def e = thrown(PersonalAccessTokenApi.ScopeNotAllowedException)
      e.message.contains('full')
    when:
      def allowed = api.create(superuser, "fiona", ['features'], null)
    then:
      allowed.scopes == ['read', 'features']
      api.allowedScopes(org.id) == ['read', 'features'] as Set
    cleanup:
      allowScopes(null)
  }

  def "every scope is allowed until the organisation chooses"() {
    expect:
      api.allowedScopes(org.id) == TokenScopes.INSTANCE.known
  }

  @CompileStatic
  static DbSystemConfig allowedScopesRow(UUID orgId) {
    return new QDbSystemConfig().id.key.eq(PersonalAccessTokenConfig.cfg_allowed_scopes).id.orgId.eq(orgId).findOne()
  }

  @CompileStatic
  static void deleteAllowedScopes(UUID orgId) {
    new QDbSystemConfig().id.key.eq(PersonalAccessTokenConfig.cfg_allowed_scopes).id.orgId.eq(orgId).delete()
  }

  private void allowScopes(List<String> scopes) {
    if (scopes == null) {
      deleteAllowedScopes(org.id)
    } else {
      def existing = allowedScopesRow(org.id)
      def value = CacheJsonMapper.mapper.writeValueAsString(scopes)
      if (existing) {
        existing.value = value
        db.save(existing)
      } else {
        def cfg = new DbSystemConfig(PersonalAccessTokenConfig.cfg_allowed_scopes, org.id, dbSuperPerson)
        cfg.value = value
        db.save(cfg)
      }
    }
    api.forgetEnabled()
  }

  @Unroll
  def "a token stored with scopes '#scopes' holds #expected, ignoring any scope this version doesn't know"() {
    given: "a token written by a later version, or by hand"
      def token = archiveToken(dbSuperPerson, "always wonder ${ranName()}", now.plus(Duration.ofDays(1)), scopes)
    expect:
      api.findActive(token.value, null).scopes == expected as Set
      api.list(superuser, null, false).find { it.id == token.row.id }.scopes == expected
    where:
      scopes                         | expected
      'read'                         | ['read']
      'full'                         | ['read', 'full']
      'features read feature-values' | ['read', 'feature-values', 'features']
      'FULL group-members'           | ['read', 'group-members', 'full']
      'keep-silent'                  | ['read']
      'read\tfull'                  | ['read', 'full']
      '  full\n'                    | ['read', 'full']
      'read,full'                    | ['read']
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
      api.create(person.id, "khon kaen", ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.NoGroupsException)
      !api.isInAnyGroup(person.id)
      api.isInAnyGroup(superuser)
  }

  def "an expiry in the past or more than a year away is refused"() {
    when:
      api.create(superuser, "always wonder", ['read'], expires)
    then:
      thrown(PersonalAccessTokenApi.InvalidExpiryException)
    where:
      expires << [Instant.now().minusSeconds(1), Instant.now().plus(Duration.ofDays(367))]
  }

  def "a year from now is allowed"() {
    when:
      def created = api.create(superuser, "keep silent", ['read'], now.plus(Duration.ofDays(365)))
    then:
      stored(created.id).whenExpires == now.plus(Duration.ofDays(365))
  }

  def "a blank or overlong name is refused"() {
    when:
      api.create(superuser, name, ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.InvalidNameException)
    where:
      name << ["   ", "x" * 101]
  }

  def "the name of an active token can't be used again, but a revoked token's can"() {
    given:
      def first = api.create(superuser, "Fwend", ['read'], null)
    when:
      api.create(superuser, "fwend", ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.NameInUseException)
    when:
      api.revoke(superuser, first.id, superuser)
      def second = api.create(superuser, "fwend", ['read'], null)
    then:
      second.name == "fwend"
  }

  def "a person can't have more than the maximum number of active tokens"() {
    given:
      api.maxPerPerson = 2
      api.create(superuser, "one", ['read'], null)
      api.create(superuser, "two", ['read'], null)
    when:
      api.create(superuser, "three", ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.TooManyTokensException)
  }

  def "revoking someone else's token is reported as not found"() {
    given:
      def created = api.create(superuser, "omu", ['read'], null)
      def other = personInNoGroup()
    expect:
      !api.revoke(other.id, created.id, other.id)
      api.revoke(superuser, created.id, superuser)
      api.revoke(superuser, created.id, superuser) // a second time changes nothing
  }

  def "revoking all of a person's tokens"() {
    given:
      api.create(superuser, "a", ['read'], null)
      api.create(superuser, "b", ['full'], null)
    when:
      def count = api.revokeAll(superuser, null)
    then:
      count >= 2
      api.list(superuser, null, false).isEmpty()
      api.list(superuser, null, true).size() >= 2
  }

  def "listing tokens that expire soon, soonest first"() {
    given:
      api.create(superuser, "in 40 days", ['read'], now.plus(Duration.ofDays(40)))
      api.create(superuser, "in 5 days", ['read'], now.plus(Duration.ofDays(5)))
      api.create(superuser, "in 20 days", ['read'], now.plus(Duration.ofDays(20)))
    when:
      def soon = api.list(superuser, 30, false)
      def all = api.list(superuser, null, false)
    then:
      soon*.name == ["in 5 days", "in 20 days"]
      all*.name.take(3) == ["in 5 days", "in 20 days", "in 40 days"]
  }

  def "the organisation's tokens are grouped by person"() {
    given: "more people than fit on a page, whose emails sort before everyone else's"
      (1..21).each {
        def person = new DbPerson.Builder().email("aaa-ling-${ranName()}@kwongpastry.example".toLowerCase())
          .name("Lingling Kwong").personType(PersonType.PERSON).build()
        db.save(person)
        tokenValue(person, "juad")
      }
    and:
      api.create(superuser, "pastry", ['read'], now.plus(Duration.ofDays(3)))
      api.create(superuser, "sirilak", ['read'], now.plus(Duration.ofDays(90)))
    when:
      def first = api.listOrganisation(7, 0, 20)
      def owner = everyone(7).find { it.person.id == superuser }
    then: "the superuser is on a later page, with only the token that expires within the 7 days"
      first.people.size() == 20
      first.pagination.total >= 22
      owner.tokens*.name == ["pastry"]
  }

  def "each listed token says how many whole days it has left, and an ended one says nothing"() {
    given: "tokens with names no other test uses, as the superuser's tokens are shared between tests"
      def names = ["khon kaen ${ranName()}", "char-siu ${ranName()}", "tofu ${ranName()}", "uni ${ranName()}"]*.toString()
      api.create(superuser, names[0], ['read'], now.plus(Duration.ofDays(12)).plus(Duration.ofHours(23)))
      api.create(superuser, names[1], ['read'], now.plus(Duration.ofHours(5)))
      def revoked = api.create(superuser, names[2], ['read'], now.plus(Duration.ofDays(20)))
      api.revoke(superuser, revoked.id, null)
      api.create(superuser, names[3], ['read'], now.plus(Duration.ofDays(2)))
    when: "a day later, once the second token has expired"
      api.clock = Clock.fixed(now.plus(Duration.ofDays(1)), ZoneOffset.UTC)
      def soon = everyone(14).find { it.person.id == superuser }.tokens
        .findAll { it.name in names }
      def all = api.list(superuser, null, true).findAll { it.name in names }
    then:
      soon.collect { [it.name, it.daysUntilExpiry] } == [[names[3], 1], [names[0], 11]]
      all.collectEntries { [it.name, it.daysUntilExpiry] } ==
        [(names[0]): 11, (names[1]): null, (names[2]): null, (names[3]): 1]
  }

  def "turning tokens off for the organisation stops new tokens"() {
    given:
      def cfg = new DbSystemConfig(PersonalAccessTokenConfig.cfg_enabled, org.id, dbSuperPerson)
      cfg.value = "false"
      db.save(cfg)
    when:
      api.create(superuser, "ling", ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.TokensDisabledException)
      !api.isEnabled(org.id)
  }

  def "the clean-up deletes tokens that ended more than the retention period ago, and keeps the rest"() {
    given: "a token revoked 91 days ago, one revoked 89 days ago, one expired 91 days ago and one still active"
      def revokedLongAgo = api.create(superuser, "always wonder", ['read'], null)
      def revokedRecently = api.create(superuser, "keep silent", ['read'], null)
      def expiredLongAgo = api.create(superuser, "juad", ['read'], now.plus(Duration.ofDays(1)))
      def active = api.create(superuser, "uni", ['full'], null)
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
      def token = api.create(superuser, "tofu", ['read'], null)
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
      def active = api.create(superuser, "isaan", ['read'], null)
      def expired = api.create(superuser, "khon kaen", ['read'], now.plus(Duration.ofDays(1)))
      endedAt(expired.id, now.minus(Duration.ofDays(1)))
    when:
      api.revokeAll(superuser, superuser)
    then:
      stored(active.id).whenRevoked == now
      stored(expired.id).whenRevoked == null
  }

  def "a page far past the end is empty rather than wrapping round to the first"() {
    given:
      api.create(superuser, "omu", ['read'], null)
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

  @Unroll
  def "the allowed scopes setting accepts #value: #accepted"() {
    given:
      def config = new PersonalAccessTokenConfig(tokenApis())
    expect:
      (config.presaveUpdateCheck([new UpdatedSystemConfig().key(PersonalAccessTokenConfig.cfg_allowed_scopes).value(value)],
        org.id) == null) == accepted
    where:
      value                          || accepted
      ['read', 'features']           || true
      ['read', '', '  ']             || true
      []                             || true
      null                           || true
      ['features', 'service-account'] || false
      'full'                         || false
      [1, 2]                         || false
  }

  def "a stored allowed scopes value always allows read and ignores unknown names; unset allows all, unreadable only read"() {
    expect:
      PersonalAccessTokenConfig.storedAllowedScopes('["features","juad"]') == ['read', 'features'] as Set
      PersonalAccessTokenConfig.storedAllowedScopes('[]') == ['read'] as Set
      PersonalAccessTokenConfig.storedAllowedScopes(null) == TokenScopes.INSTANCE.known
      PersonalAccessTokenConfig.storedAllowedScopes('null') == TokenScopes.INSTANCE.known
      PersonalAccessTokenConfig.storedAllowedScopes('not json') == ['read'] as Set
      PersonalAccessTokenConfig.storedAllowedScopes('{"features": true}') == ['read'] as Set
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
      api.create(person.id, "fwend", ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.NoGroupsException)
  }

  def "someone whose password an admin has reset can't be given a token until they choose a new one"() {
    given: "the reset has committed, as it may have between a create's session check and its lock on the owner"
      def owner = db.find(DbPerson, superuser)
      owner.passwordRequiresReset = true
      db.save(owner)
    when:
      api.create(superuser, "keep silent", ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.PasswordResetPendingException)
      api.list(superuser, null, true).every { it.name != "keep silent" }
    cleanup:
      owner.passwordRequiresReset = false
      db.save(owner)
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
      api.create(superuser, "always wonder", ['read'], now.plusSeconds(2))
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
