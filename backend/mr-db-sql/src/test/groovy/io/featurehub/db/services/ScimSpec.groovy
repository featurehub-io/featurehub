package io.featurehub.db.services

import io.featurehub.db.utils.LowerCaseEmails
import io.featurehub.db.api.Opts

import io.ebean.test.LoggedSql
import groovy.transform.CompileStatic
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.ScimAttribute
import io.featurehub.db.api.ScimPersonChange
import io.featurehub.db.api.ScimQuery
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.ScimUserApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbGroupMemberKey
import io.featurehub.db.model.DbLogin
import io.featurehub.db.model.DbPerson
import io.featurehub.db.password.PasswordSalter
import io.featurehub.db.model.DbScimToken
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbLogin
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.db.model.query.QDbScimToken
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.mr.model.PersonType
import io.featurehub.systemcfg.ScimConfig
import io.featurehub.systemcfg.SiteConfig

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class ScimSpec extends Base2Spec {
  ScimTokenSqlApi tokens
  ScimUserSqlApi users
  PersonalAccessTokenSqlApi pats
  Instant now

  def setup() {
    now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
    tokens = new ScimTokenSqlApi(convertUtils)
    tokens.clock = Clock.fixed(now, ZoneOffset.UTC)
    users = new ScimUserSqlApi(convertUtils, tokens, archiveStrategy)
    pats = new PersonalAccessTokenSqlApi(convertUtils)
    clearScim(org.id)
  }

  @CompileStatic
  static void clearScim(UUID orgId) {
    new QDbScimToken().whenRevoked.isNull().asUpdate().set("whenRevoked", Instant.now()).update()
    new QDbSystemConfig().id.orgId.eq(orgId).id.key.in(ScimConfig.cfg_enabled, ScimConfig.cfg_seat_cap,
      ScimConfig.cfg_allow_superuser_email, SiteConfig.cfg_url).delete()
  }

  @CompileStatic
  static DbScimToken storedToken(UUID id) {
    return new QDbScimToken().id.eq(id).findOne()
  }

  @CompileStatic
  static DbPerson storedPerson(UUID id) {
    return new QDbPerson().id.eq(id).findOne()
  }

  @CompileStatic
  static int groupsOf(UUID personId) {
    return new QDbGroupMember().person.id.eq(personId).findCount()
  }

  @CompileStatic
  static int sessionsOf(UUID personId) {
    return new QDbLogin().person.id.eq(personId).findCount()
  }

  @CompileStatic
  static boolean patRevoked(UUID id) {
    return new QDbPersonalAccessToken().id.eq(id).findOne().whenRevoked != null
  }

  @CompileStatic
  static void removeSetting(UUID orgId, String key) {
    new QDbSystemConfig().id.orgId.eq(orgId).id.key.eq(key).delete()
  }

  void setting(String key, String json) {
    removeSetting(org.id, key)
    def cfg = new DbSystemConfig(key, org.id, dbSuperPerson)
    cfg.value = json
    db.save(cfg)
    tokens.forgetSettings()
  }

  String uniq() {
    return ranName().toLowerCase()
  }

  ScimPersonChange change(String email, String name = 'Lingling Kwong', String externalId = null, boolean active = true) {
    return new ScimPersonChange(email, name, externalId, active)
  }

  DbPerson serviceAccount(PersonType type) {
    def person = new DbPerson.Builder().email("${UUID.randomUUID()}@${type == PersonType.SERVICEACCOUNT ? 'admin' : 'sdk'}.sa.featurehub.io")
      .name("kwong pastry robot").personType(type).build()
    db.save(person)
    return person
  }

  // ---- tokens

  def "a new token is returned once with its value, and only its hash is stored"() {
    when:
      def created = tokens.create("  okta  ", null, superuser)
      def row = storedToken(created.info.id)
    then:
      AccessTokenFormat.INSTANCE.isWellFormed(created.token, AccessTokenKind.SCIM)
      created.info.name == 'okta'
      row.tokenHash == AccessTokenFormat.INSTANCE.hash(created.token)
      row.tokenHint == AccessTokenFormat.INSTANCE.hint(created.token)
      row.whoCreated == superuser
      row.organization.id == org.id
    and: "it lasts a year by default"
      row.whenExpires == now.plus(Duration.ofDays(365))
  }

  def "at most two tokens are active, so one can be replaced without an outage"() {
    given:
      tokens.create("entra", null, superuser)
      def second = tokens.create("entra replacement", null, superuser)
    when:
      tokens.create("a third", null, superuser)
    then:
      thrown(ScimTokenApi.TooManyTokensException)
    when: "one is revoked"
      tokens.revoke(second.info.id, superuser)
      def third = tokens.create("a third", null, superuser)
    then:
      tokens.list()*.name == ['entra', 'a third']
      third.info.name == 'a third'
  }

  def "a token's name and expiry are checked"() {
    when:
      tokens.create(name, expires, superuser)
    then:
      thrown(exception)
    where:
      name        | expires                                  || exception
      '   '       | null                                     || ScimTokenApi.InvalidNameException
      'x' * 101   | null                                     || ScimTokenApi.InvalidNameException
      'okta'      | Instant.now().minusSeconds(60)           || ScimTokenApi.InvalidExpiryException
      'okta'      | Instant.now().plus(Duration.ofDays(400)) || ScimTokenApi.InvalidExpiryException
  }

  def "an active token is found and its use recorded; a revoked or expired one, or a made up one, is not"() {
    given:
      def good = tokens.create("okta", null, superuser)
      def revoked = tokens.create("old okta", null, superuser)
      tokens.revoke(revoked.info.id, superuser)
    when:
      def found = tokens.findActive(good.token, '203.0.113.7')
    then:
      found.id == good.info.id
      found.organisationId == org.id
      storedToken(good.info.id).whenLastUsed == now
      storedToken(good.info.id).lastUsedIp == '203.0.113.7'
      tokens.findActive(revoked.token, null) == null
      tokens.findActive(AccessTokenFormat.INSTANCE.generate(AccessTokenKind.SCIM), null) == null
      storedToken(revoked.info.id).whoRevoked == superuser
    when: "time passes beyond its expiry"
      tokens.clock = Clock.fixed(now.plus(Duration.ofDays(366)), ZoneOffset.UTC)
    then:
      tokens.findActive(good.token, null) == null
  }

  def "revoking a token that isn't active says so"() {
    expect:
      !tokens.revoke(UUID.randomUUID(), superuser)
  }

  // ---- settings

  def "SCIM is off until it is turned on, and the change is seen once the settings are forgotten"() {
    expect:
      !tokens.isEnabled()
    when:
      def cfg = new DbSystemConfig(ScimConfig.cfg_enabled, org.id, dbSuperPerson)
      cfg.value = 'true'
      db.save(cfg)
    then: "still the cached answer"
      !tokens.isEnabled()
    when:
      tokens.forgetSettings()
    then:
      tokens.isEnabled()
  }

  def "the base URL comes from the site URL, with a warning when an identity provider can't reach it"() {
    when:
      if (site != null) setting(SiteConfig.cfg_url, site)
      def settings = tokens.settings()
    then:
      settings.baseUrl == url
      (settings.baseUrlWarning != null) == warned
    where:
      site                              || url                                     | warned
      null                              || 'http://localhost:8085/scim/v2'          | true
      '"https://flags.omuandco.example/"' || 'https://flags.omuandco.example/scim/v2' | false
      '"http://flags.omuandco.example"' || 'http://flags.omuandco.example/scim/v2'   | true
      '"https://127.0.0.1"'             || 'https://127.0.0.1/scim/v2'               | true
  }

  def "the settings report whether SCIM may change a superuser's email address, off until it is turned on"() {
    expect:
      !tokens.settings().allowSuperuserEmailChange
    when:
      setting(ScimConfig.cfg_allow_superuser_email, 'true')
    then:
      tokens.settings().allowSuperuserEmailChange
  }

  def "the seat cap and the seats in use are reported"() {
    when:
      setting(ScimConfig.cfg_seat_cap, '250')
      def settings = tokens.settings()
    then:
      settings.seatCap == 250
      settings.activeSeats == ScimUserSqlApi.activeSeats()
      settings.activeSeats > 0
  }

  // ---- people

  def "service accounts are never listed, returned, changed or deleted"() {
    given:
      def admin = serviceAccount(PersonType.SERVICEACCOUNT)
      def sdk = serviceAccount(PersonType.SDKSERVICEACCOUNT)
    expect:
      users.get(admin.id) == null
      users.get(sdk.id) == null
      users.find(new ScimQuery.Eq(ScimAttribute.USER_NAME, admin.email), 1, 100).total == 0
      users.find(null, 1, 100000).people.every { it.email.indexOf('.sa.featurehub.io') < 0 }
      users.replace(admin.id, change("ling-${uniq()}@omuandco.example"), null) == null
      !users.delete(sdk.id, null)
      storedPerson(admin.id).whenArchived == null
  }

  /** the migrator the 1.23 migration adds (the test database is made from the model, not the migrations) */
  DbPerson migrator() {
    def existing = findMigrator()
    if (existing != null) return existing
    def person = new DbPerson.Builder().email('migrator@internal.featurehub.io').name('Migrator')
      .personType(PersonType.PERSON).build()
    person.id = new UUID(0, 0)
    person.whenArchived = java.time.LocalDateTime.now()
    db.save(person)
    return person
  }

  @CompileStatic
  static DbPerson findMigrator() {
    return new QDbPerson().email.eq('migrator@internal.featurehub.io').findOne()
  }

  def "FeatureHub's own migrator is never listed, returned, changed or deleted, and no one can be given its address"() {
    given: "the migrator the migrations add"
      def internal = migrator()
    expect:
      internal != null
      internal.personType == PersonType.PERSON
      users.get(internal.id) == null
      users.find(null, 1, 100000).people.every { it.id != internal.id }
      users.find(new ScimQuery.Eq(ScimAttribute.USER_NAME, internal.email), 1, 10).total == 0
      users.replace(internal.id, change("ling-${uniq()}@omuandco.example"), null) == null
      !users.delete(internal.id, null)
    when:
      users.create(change("kwong@internal.featurehub.io"))
    then:
      thrown(ScimUserApi.InvalidException)
  }

  def "no one can be given a service account's address"() {
    when:
      users.create(change("${UUID.randomUUID()}@admin.sa.featurehub.io"))
    then:
      thrown(ScimUserApi.InvalidException)
    when:
      def person = users.create(change("orm-${uniq()}@omuandco.example"))
      users.replace(person.id, change("${UUID.randomUUID()}@sdk.sa.featurehub.io"), null)
    then:
      thrown(ScimUserApi.InvalidException)
  }

  def "a person is created active, with no password, and found by any filter on an indexed attribute"() {
    given:
      def email = "Ling-${uniq()}@OmuAndCo.example"
      def externalId = "okta-${uniq()}"
    when:
      def created = users.create(change(email, 'หลิงหลิง ศิริลักษณ์ คอง', externalId))
      def stored = storedPerson(created.id)
    then:
      created.email == email.toLowerCase()
      created.active
      stored.personType == PersonType.PERSON
      stored.password == null
      stored.externalId == externalId
    and:
      users.find(new ScimQuery.Eq(ScimAttribute.USER_NAME, email.toUpperCase()), 1, 10).people*.id == [created.id]
      users.find(new ScimQuery.Eq(ScimAttribute.EXTERNAL_ID, externalId), 1, 10).people*.id == [created.id]
      users.find(new ScimQuery.And([new ScimQuery.Eq(ScimAttribute.DISPLAY_NAME, 'หลิงหลิง ศิริลักษณ์ คอง'),
                                    new ScimQuery.Eq(ScimAttribute.EXTERNAL_ID, externalId)]), 1, 10).people*.id == [created.id]
      users.find(new ScimQuery.Or([new ScimQuery.Eq(ScimAttribute.EXTERNAL_ID, 'nobody'),
                                   new ScimQuery.Eq(ScimAttribute.USER_NAME, email)]), 1, 10).people*.id == [created.id]
      users.find(new ScimQuery.And([new ScimQuery.Eq(ScimAttribute.EXTERNAL_ID, 'nobody'),
                                    new ScimQuery.Eq(ScimAttribute.USER_NAME, email)]), 1, 10).total == 0
  }

  def "paging counts from 1 and returns the total"() {
    given:
      def externalBase = "page-${uniq()}"
      def made = (1..3).collect { users.create(change("juad-${it}-${uniq()}@omuandco.example", "Juad ${externalBase}")) }
      def query = new ScimQuery.Eq(ScimAttribute.DISPLAY_NAME, "Juad ${externalBase}")
    when:
      def first = users.find(query, 1, 2)
      def second = users.find(query, 3, 2)
      def none = users.find(query, 1, 0)
    then:
      first.total == 3
      first.people.size() == 2
      second.people.size() == 1
    and: "the pages don't overlap and together hold everyone, as the order is stable"
      (first.people*.id + second.people*.id) as Set == made*.id as Set
      none.total == 3
      none.people.isEmpty()
  }

  def "the same userName or externalId can't be given to two people"() {
    given:
      def externalId = "entra-${uniq()}"
      def ling = users.create(change("ling-${uniq()}@omuandco.example", 'Ling', externalId))
      def orm = users.create(change("orm-${uniq()}@omuandco.example", 'Orm'))
    when:
      users.create(change(ling.email))
    then:
      thrown(ScimUserApi.ConflictException)
    when:
      users.replace(orm.id, change(ling.email, 'Orm'), null)
    then:
      thrown(ScimUserApi.ConflictException)
    when:
      users.replace(orm.id, change(orm.email, 'Orm', externalId), null)
    then:
      thrown(ScimUserApi.ConflictException)
      storedPerson(orm.id).externalId == null
  }

  def "deactivating archives the person, revokes their tokens and ends their sessions, and keeps their groups"() {
    given:
      def person = users.create(change("kornaphat-${uniq()}@omuandco.example", 'Orm Kornaphat'))
      new DbGroupMember(new DbGroupMemberKey(person.id, groupSqlApi.findOrganizationAdminGroup(org.id, io.featurehub.db.api.Opts.empty()).id)).save()
      def pat = pats.create(person.id, 'orm laptop', ['read'], null)
      new DbLogin.Builder().person(storedPerson(person.id)).token("session-${uniq()}").lastSeen(now).build().save()
      givePassword(person.id, 'keep-silent-1')
      assert canSignIn(person.email, 'keep-silent-1')
    when:
      def replaced = users.replace(person.id, change(person.email, 'Orm Kornaphat', null, false), null)
    then:
      !replaced.active
      storedPerson(person.id).whenArchived != null
      patRevoked(pat.id)
      sessionsOf(person.id) == 0
      groupsOf(person.id) == 1
    and: "they can still be found, as inactive, so the identity provider can activate them again"
      !users.find(new ScimQuery.Eq(ScimAttribute.USER_NAME, person.email), 1, 10).people[0].active
    when:
      def again = users.replace(person.id, change(person.email, 'Orm Kornaphat', null, true), null)
    then:
      again.active
      storedPerson(person.id).whenArchived == null
    and: "the old token stays revoked"
      patRevoked(pat.id)
    and: "their old local password no longer lets them in"
      storedPerson(person.id).passwordRequiresReset
      !canSignIn(person.email, 'keep-silent-1')
  }

  void givePassword(UUID personId, String password) {
    def stored = storedPerson(personId)
    stored.password = new PasswordSalter().saltAnyPassword(password, DbPerson.DEFAULT_PASSWORD_ALGORITHM)
    stored.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
    stored.save()
  }

  boolean canSignIn(String email, String password) {
    return new AuthenticationSqlApi(convertUtils).login(email, password) != null
  }

  def "creating someone who was deactivated activates them again rather than failing"() {
    given:
      def person = users.create(change("fiona-${uniq()}@omuandco.example", 'Fiona', null, false))
      givePassword(person.id, 'always-wonder-2')
    expect:
      !person.active
    when:
      def again = users.create(change(person.email, 'Fiona Kwong'))
    then:
      again.id == person.id
      again.active
      again.name == 'Fiona Kwong'
      storedPerson(person.id).passwordRequiresReset
      !canSignIn(person.email, 'always-wonder-2')
  }

  def "deleting deactivates the person and takes them out of every group"() {
    given:
      def person = users.create(change("chago-${uniq()}@omuandco.example", 'Chago'))
      new DbGroupMember(new DbGroupMemberKey(person.id, groupSqlApi.findOrganizationAdminGroup(org.id, io.featurehub.db.api.Opts.empty()).id)).save()
    when:
      def deleted = users.delete(person.id, null)
    then:
      deleted
      storedPerson(person.id).whenArchived != null
      groupsOf(person.id) == 0
  }

  def "a change against an old version is refused"() {
    given:
      def person = users.create(change("tofu-${uniq()}@omuandco.example", 'Tofu'))
    when:
      users.replace(person.id, change(person.email, 'Tofu 2'), person.version + 1)
    then:
      thrown(ScimUserApi.VersionMismatchException)
    when:
      users.delete(person.id, person.version + 1)
    then:
      thrown(ScimUserApi.VersionMismatchException)
    when:
      def replaced = users.replace(person.id, change(person.email, 'Tofu 2'), person.version)
    then:
      replaced.name == 'Tofu 2'
      replaced.version > person.version
  }

  def "the seat cap stops SCIM adding or activating anyone past it, but not adding someone inactive"() {
    given:
      def inactive = users.create(change("uni-${uniq()}@omuandco.example", 'Uni', null, false))
      // the seats are counted in a transaction of their own, which only sees what is committed
      db.currentTransaction()?.commitAndContinue()
      setting(ScimConfig.cfg_seat_cap, "${ScimUserSqlApi.activeSeats()}")
    when:
      users.create(change("abu-${uniq()}@omuandco.example", 'Abu Chicken Kwong'))
    then:
      thrown(ScimUserApi.SeatCapException)
    when:
      users.replace(inactive.id, change(inactive.email, 'Uni', null, true), null)
    then:
      thrown(ScimUserApi.SeatCapException)
      storedPerson(inactive.id).whenArchived != null
    when: "someone inactive can still be added"
      def another = users.create(change("char-siu-${uniq()}@omuandco.example", 'Char-siu', null, false))
    then:
      !another.active
    when: "the cap is raised by one"
      setting(ScimConfig.cfg_seat_cap, "${ScimUserSqlApi.activeSeats() + 1}")
      def fits = users.replace(inactive.id, change(inactive.email, 'Uni', null, true), null)
    then:
      fits.active
  }

  def "the seats are counted only once the organisation's row is locked"() {
    given:
      setting(ScimConfig.cfg_seat_cap, "${ScimUserSqlApi.activeSeats() + 10}")
    when:
      List<String> sql
      LoggedSql.start()
      try {
        users.create(change("fwend-${uniq()}@omuandco.example", 'Fwend'))
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      def lock = sql.findIndexOf { it.contains('from fh_organization') && it.contains('for update') }
      def count = sql.findIndexOf { it.contains('count(*)') && it.contains('from fh_person') }
      lock >= 0
      count > lock
  }

  def "activating someone under a seat cap locks the organisation before them, the order SCIM's group changes use: #how"() {
    given: "a directory group change locks the organisation, then the people it changes, so this must not lock the other way"
      def inactive = users.create(change("juad-${uniq()}@omuandco.example", 'Juad', null, false))
      db.currentTransaction()?.commitAndContinue()
      setting(ScimConfig.cfg_seat_cap, "${ScimUserSqlApi.activeSeats() + 10}")
    when:
      List<String> sql
      LoggedSql.start()
      try {
        if (how == 'activated again') {
          users.replace(inactive.id, change(inactive.email, 'Juad', null, true), null)
        } else {
          users.create(change("tofu-${uniq()}@omuandco.example", 'Tofu'))
        }
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      def organisation = sql.findIndexOf { it.contains('from fh_organization') && it.contains('for update') }
      def person = sql.findIndexOf { it.contains('from fh_person') && it.contains('for update') }
      organisation >= 0
      person > organisation
    where:
      how << ['activated again', 'created active']
  }

  def "SCIM changes a superuser's email address only while the organisation allows it; anyone else's always"() {
    given:
      def ling = users.create(change("ling-${uniq()}@kwongpastry.example"))
      def orm = users.create(change("orm-${uniq()}@kwongpastry.example"))
      groupSqlApi.systemAddPersonsToGroup(groupSqlApi.findOrganizationAdminGroup(org.id, Opts.empty()).id,
        [ling.id], Opts.empty())
    when: "the identity provider moves the superuser to an address someone else may control"
      users.replace(ling.id, change("lingling-${uniq()}@kwongpastry.example"), null)
    then:
      thrown(ScimUserApi.NotAllowedException)
      storedPerson(ling.id).email == ling.email
    when: "someone who isn't a superuser"
      def moved = "orm-moved-${uniq()}@kwongpastry.example".toString()
      users.replace(orm.id, change(moved), null)
    then:
      storedPerson(orm.id).email == moved
    when: "the organisation allows it"
      setting(ScimConfig.cfg_allow_superuser_email, 'true')
      def allowed = "lingling-${uniq()}@kwongpastry.example".toString()
      users.replace(ling.id, change(allowed), null)
    then:
      storedPerson(ling.id).email == allowed
    when: "anything else about a superuser still changes while it isn't allowed"
      setting(ScimConfig.cfg_allow_superuser_email, 'false')
      users.replace(ling.id, change(allowed, 'Lingling Kwong', 'ext-ling'), null)
    then:
      storedPerson(ling.id).externalId == 'ext-ling'
  }

  def "a superuser the identity provider deactivates is deactivated, keeping the address SCIM may not change"() {
    given:
      def ling = users.create(change("ling-${uniq()}@kwongpastry.example"))
      groupSqlApi.systemAddPersonsToGroup(groupSqlApi.findOrganizationAdminGroup(org.id, Opts.empty()).id,
        [ling.id], Opts.empty())
    when: "the identity provider has a new address for them, and deactivates them with it, as a PUT of the whole user"
      users.replace(ling.id, change("former-ling-${uniq()}@kwongpastry.example", 'Lingling Kwong', null, false), null)
    then:
      storedPerson(ling.id).whenArchived != null
      storedPerson(ling.id).email == ling.email
  }

  def "an address in other capitals is the same address, so a superuser's can be given in lower case"() {
    given:
      def ling = users.create(change("ling-${uniq()}@kwongpastry.example"))
      groupSqlApi.systemAddPersonsToGroup(groupSqlApi.findOrganizationAdminGroup(org.id, Opts.empty()).id,
        [ling.id], Opts.empty())
      def shouted = ling.email.toUpperCase()
      setEmail(ling.id, shouted)
    when:
      users.replace(ling.id, change(ling.email, 'Lingling Kwong', 'ext-ling'), null)
    then:
      storedPerson(ling.id).email == ling.email
      storedPerson(ling.id).externalId == 'ext-ling'
  }

  def "a superuser of another organisation keeps their address while that organisation doesn't allow SCIM to change it"() {
    given: "Orm is a superuser of another organisation only"
      def orm = users.create(change("orm-${uniq()}@kwongpastry.example"))
      def other = superuserOfAnotherOrganisation(orm.id, dbSuperPerson)
      setting(ScimConfig.cfg_allow_superuser_email, 'true')
    and: "with two organisations, this one is named rather than found as the only one"
      def thisOrganisation = org.id
      users = new ScimUserSqlApi(new ConvertUtils(encryptionService) {
        @Override
        UUID organizationId() { return thisOrganisation }
      }, tokens, archiveStrategy)
    when: "this organisation, which allows it, is asked to change their address"
      users.replace(orm.id, change("ormkorn-${uniq()}@kwongpastry.example"), null)
    then:
      thrown(ScimUserApi.NotAllowedException)
      storedPerson(orm.id).email == orm.email
    when: "the other organisation allows it too"
      def allowed = new DbSystemConfig(ScimConfig.cfg_allow_superuser_email, other, dbSuperPerson)
      allowed.value = 'true'
      db.save(allowed)
      def moved = "ormkorn-${uniq()}@kwongpastry.example".toString()
      users.replace(orm.id, change(moved), null)
    then:
      storedPerson(orm.id).email == moved
  }

  def "an address an admin typed in capitals before addresses were lower-cased is the same person to SCIM once the migration has run: found, never made twice, never taken"() {
    given: "an admin edited Ling's address in capitals, as the admin app stored it then"
      def email = "ling-${uniq()}@kwongpastry.example".toString()
      def ling = users.create(change(email)).id
      setEmail(ling, email.toUpperCase())
      def ormExternalId = "ext-orm-${uniq()}".toString()
      def orm = users.create(change("orm-${uniq()}@kwongpastry.example", 'Orm', ormExternalId)).id
    and: "the migration lower-cases stored addresses"
      new LowerCaseEmails(db).lowerCase()
    expect: "the identity provider finds them by its own lower case address"
      users.find(new ScimQuery.Eq(ScimAttribute.USER_NAME, email), 1, 10).people*.id == [ling]
      users.find(new ScimQuery.And([new ScimQuery.Eq(ScimAttribute.USER_NAME, email),
        new ScimQuery.Eq(ScimAttribute.DISPLAY_NAME, 'lingling kwong')]), 1, 10).people*.id == [ling]
    and: "also when another part of an or finds someone else"
      def either = users.find(new ScimQuery.Or([new ScimQuery.Eq(ScimAttribute.USER_NAME, email),
        new ScimQuery.Eq(ScimAttribute.EXTERNAL_ID, ormExternalId)]), 1, 10)
      either.total == 2
      either.people*.id as Set == [ling, orm] as Set
    when: "it creates them anyway"
      users.create(change(email))
    then:
      thrown(ScimUserApi.ConflictException)
      peopleWithEmail(email) == 1
    when: "it gives someone else their address"
      users.replace(orm, change(email), null)
    then:
      thrown(ScimUserApi.ConflictException)
      peopleWithEmail(email) == 1
  }

  def "a deleted person whose address was stored in capitals comes back once the migration has run, with the address SCIM gives"() {
    given:
      def email = "juad-${uniq()}@kwongpastry.example".toString()
      def juad = users.create(change(email)).id
      users.delete(juad, null)
      setEmail(juad, email.toUpperCase())
      new LowerCaseEmails(db).lowerCase()
    when:
      def back = users.create(change(email))
    then:
      back.id == juad
      storedPerson(juad).whenArchived == null
      storedPerson(juad).email == email
  }

  def "someone coming back can't use an invitation they never accepted"() {
    given: "Fiona was invited, never registered, and was deleted"
      def email = "fiona-${uniq()}@kwongpastry.example".toString()
      def fiona = users.create(change(email)).id
      setInvitation(fiona)
      users.delete(fiona, null)
    when: "the identity provider makes her active again"
      users.create(change(email))
    then:
      storedPerson(fiona).token == null
      storedPerson(fiona).tokenExpiry == null
    when: "and a PUT that reactivates does the same"
      setInvitation(fiona)
      users.replace(fiona, change(email, 'Fiona', null, false), null)
      setInvitation(fiona)
      users.replace(fiona, change(email, 'Fiona'), null)
    then:
      storedPerson(fiona).token == null
  }

  @CompileStatic
  static int peopleWithEmail(String email) {
    return new QDbPerson().email.ieq(email).findCount()
  }

  @CompileStatic
  static void setInvitation(UUID personId) {
    new QDbPerson().id.eq(personId).asUpdate().set("token", "keep-silent-${UUID.randomUUID()}".toString())
      .set("tokenExpiry", java.time.LocalDateTime.now().plusDays(7)).update()
  }

  @CompileStatic
  static void setEmail(UUID personId, String email) {
    new QDbPerson().id.eq(personId).asUpdate().set("email", email).update()
  }

  /** another organisation, with [personId] in its superuser group: its id */
  @CompileStatic
  static UUID superuserOfAnotherOrganisation(UUID personId, DbPerson creator) {
    def organisation = new DbOrganization.Builder().name("Omu & Co ${UUID.randomUUID()}").build()
    organisation.save()
    def admins = new DbGroup.Builder().name('Omu superusers').adminGroup(true).owningOrganization(organisation)
      .whoCreated(creator).build()
    admins.save()
    new DbGroupMember(new DbGroupMemberKey(personId, admins.id)).save()
    return organisation.id
  }

  def "the superuser email setting is checked when it is saved"() {
    expect:
      new ScimConfig(Mock(org.glassfish.hk2.api.IterableProvider)).presaveUpdateCheck([new io.featurehub.mr.model.UpdatedSystemConfig().key(ScimConfig.cfg_allow_superuser_email).value(value)], org.id) == problem
    where:
      value  || problem
      true   || null
      false  || null
      'true' || 'scim.allow-superuser-email-change must be true or false'
  }

  def "the seat cap setting is checked when it is saved"() {
    expect:
      new ScimConfig(Mock(org.glassfish.hk2.api.IterableProvider)).presaveUpdateCheck([new io.featurehub.mr.model.UpdatedSystemConfig().key(ScimConfig.cfg_seat_cap).value(value)], org.id) == problem
    where:
      value || problem
      10    || null
      null  || null
      0     || 'scim.seat-cap must be a whole number of at least 1, or empty for no cap'
      2.5   || 'scim.seat-cap must be a whole number of at least 1, or empty for no cap'
      'ten' || 'scim.seat-cap must be a whole number of at least 1, or empty for no cap'
  }

  // ---- the organisation's row is locked before a person's by every SCIM create, and every replace that leaves someone
  // active, whether or not there is a seat cap: a cap saved in the moment between the look and the lock would otherwise
  // have them take the two the other way round from a directory group change

  /** runs [change] in another thread while this transaction holds the organisation's row: whether it had to wait */
  Map whileOrganisationLocked(Closure change) {
    db.currentTransaction()?.commitAndContinue()
    lockOrganisation(org.id)
    def result = [:]
    def other = Thread.start {
      try {
        result.value = change()
      } catch (Throwable t) {
        result.error = t
      }
    }
    other.join(300)
    result.waited = other.isAlive()
    db.currentTransaction()?.commitAndContinue()
    other.join(10000)
    assert !other.isAlive()
    return result
  }

  @CompileStatic
  static void lockOrganisation(UUID orgId) {
    new io.featurehub.db.model.query.QDbOrganization().id.eq(orgId).forUpdate().findOne()
  }

  def "creating someone active locks the organisation first, though there is no seat cap"() {
    when:
      def created = whileOrganisationLocked { users.create(change("ling-${uniq()}@kwongpastry.example")) }
    then:
      created.error == null
      created.waited
  }

  def "replacing someone who stays active locks the organisation first, though there is no seat cap"() {
    given:
      def email = "orm-${uniq()}@omuandco.example"
      def orm = users.create(change(email, 'Orm'))
    when:
      def replaced = whileOrganisationLocked { users.replace(orm.id, change(email, 'Orm Kornaphat'), null) }
    then:
      replaced.error == null
      replaced.waited
  }

  def "deactivating someone doesn't wait for the organisation"() {
    given:
      def email = "fwend-${uniq()}@omuandco.example"
      def fwend = users.create(change(email, 'Fwend'))
    when:
      def replaced = whileOrganisationLocked { users.replace(fwend.id, change(email, 'Fwend', null, false), null) }
    then:
      replaced.error == null
      !replaced.waited
  }
}
