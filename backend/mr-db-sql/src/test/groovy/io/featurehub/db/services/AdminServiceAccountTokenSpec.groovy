package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.ebean.test.LoggedSql
import io.featurehub.db.api.CreatedServicePerson
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.db.model.DbLogin
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPersonalAccessToken
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbLogin
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.mr.model.PersonType
import io.featurehub.systemcfg.PersonalAccessTokenConfig
import org.apache.commons.lang3.RandomStringUtils

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * An admin service account's tokens are personal access tokens: the one creating or resetting the account gives it,
 * and the ones it had before, moved out of the session table by the migration.
 */
class AdminServiceAccountTokenSpec extends Base2Spec {
  PersonalAccessTokenSqlApi api
  PersonSqlApi personSqlApi
  AuthenticationSqlApi authenticationSqlApi
  Instant now

  def setup() {
    now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
    api = new PersonalAccessTokenSqlApi(convertUtils)
    api.clock = Clock.fixed(now, ZoneOffset.UTC)
    personSqlApi = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi, api)
    authenticationSqlApi = new AuthenticationSqlApi(convertUtils)
    // the superuser and organisation the base spec made, so the new transactions below can see them
    commit()
  }

  def cleanup() {
    turnTokensOn(org.id)
    commit()
    api.forgetEnabled()
  }

  /**
   * creating and resetting an admin service account run in a new transaction of their own, so they only see what the
   * test has committed
   */
  void commit() {
    db.currentTransaction()?.commitAndContinue()
  }

  // query beans are only enhanced for statically compiled code
  @CompileStatic
  static DbPersonalAccessToken stored(UUID id) {
    return new QDbPersonalAccessToken().id.eq(id).findOne()
  }

  @CompileStatic
  static List<DbPersonalAccessToken> tokensOf(UUID personId) {
    return new QDbPersonalAccessToken().person.id.eq(personId).orderBy().name.asc().findList()
  }

  @CompileStatic
  static List<String> loginsOf(UUID personId) {
    return new QDbLogin().person.id.eq(personId).findList().collect { it.token }
  }

  @CompileStatic
  static int peopleNamed(String name) {
    return new QDbPerson().name.eq(name).findCount()
  }

  @CompileStatic
  static DbPerson dbPerson(UUID id) {
    return new QDbPerson().id.eq(id).findOne()
  }

  @CompileStatic
  static void turnTokensOn(UUID orgId) {
    new QDbSystemConfig().id.key.eq(PersonalAccessTokenConfig.cfg_enabled).id.orgId.eq(orgId).delete()
  }

  /** a token as admin service accounts had them before: 48 letters and digits, kept in the session table */
  static String legacyToken() {
    return RandomStringUtils.secure().nextAlphanumeric(48)
  }

  void login(DbPerson person, String token, Instant lastSeen) {
    new DbLogin.Builder().person(person).token(token).lastSeen(lastSeen).build().save()
    commit()
  }

  DbPerson adminServiceAccount(String name, boolean archived = false) {
    def id = UUID.randomUUID()
    def person = new DbPerson.Builder()
      .email("${id}@admin.sa.featurehub.io")
      .name(name)
      .personType(PersonType.SERVICEACCOUNT)
      .build()
    person.id = id
    if (archived) {
      person.whenArchived = java.time.LocalDateTime.now()
    }
    db.save(person)
    commit()
    return person
  }

  def "creating an admin service account gives it a full personal access token for a year, even in no group"() {
    when:
      def created = personSqlApi.createServicePerson("Abu Chicken Kwong", superuser)
      def found = api.findActive(created.token, null)
      def row = tokensOf(created.person.id.id).first()
    then:
      AccessTokenFormat.INSTANCE.isWellFormed(created.token, AccessTokenKind.PERSONAL)
      found.person.id.id == created.person.id.id
      found.person.personType == PersonType.SERVICEACCOUNT
      found.scopes == ['read', 'full'] as Set
      found.whenExpires == now.plus(Duration.ofDays(365))
      created.whenTokenExpires.toInstant() == now.plus(Duration.ofDays(365))
      row.name == PersonSqlApi.ADMIN_SERVICE_ACCOUNT_TOKEN_NAME
      !row.legacy
    and: "it is refused until the account joins a group"
      !found.ownerInAnyGroup
    and: "it is not a session"
      authenticationSqlApi.findSession(created.token) == null
      loginsOf(created.person.id.id).isEmpty()
  }

  def "resetting an admin service account replaces all its tokens, and any left in the session table, with one"() {
    given:
      def created = personSqlApi.createServicePerson("Fiona", superuser)
      def account = dbPerson(created.person.id.id)
      def leftOver = legacyToken()
      login(account, leftOver, now)
    when:
      def reset = personSqlApi.resetServicePersonToken(account.id)
    then:
      api.findActive(created.token, null) == null
      api.findActive(reset.token, null).person.id.id == account.id
      reset.whenTokenExpires.toInstant() == now.plus(Duration.ofDays(365))
      loginsOf(account.id).isEmpty()
      tokensOf(account.id).count { it.whenRevoked == null } == 1
  }

  def "making an admin service account locks the organisation before it saves the account, as a token's create does"() {
    given: "the account's save takes a key lock on the admin making it, whose own token create takes the organisation first"
      commit()
    when:
      List<String> sql
      LoggedSql.start()
      try {
        personSqlApi.createServicePerson("Isaan", superuser)
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      def organisation = sql.findIndexOf { it.contains('from fh_organization') && it.contains('for update') }
      def account = sql.findIndexOf { it.contains('insert into fh_person ') }
      organisation >= 0
      account > organisation
  }

  def "resetting an admin service account locks the organisation, then the account, as its new token's create does"() {
    given:
      def created = personSqlApi.createServicePerson("Kwong Pastry", superuser)
      commit()
    when:
      List<String> sql
      LoggedSql.start()
      try {
        personSqlApi.resetServicePersonToken(created.person.id.id)
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      def organisation = sql.findIndexOf { it.contains('from fh_organization') && it.contains('for update') }
      def person = sql.findIndexOf { it.contains('from fh_person') && it.contains('for update') }
      organisation >= 0
      person > organisation
  }

  def "an admin service account can't be made while tokens are turned off, as it would have no token"() {
    given:
      def cfg = new DbSystemConfig(PersonalAccessTokenConfig.cfg_enabled, org.id, dbSuperPerson)
      cfg.value = "false"
      db.save(cfg)
      commit()
      api.forgetEnabled()
    when:
      personSqlApi.createServicePerson("Tofu", superuser)
    then:
      thrown(PersonalAccessTokenApi.TokensDisabledException)
  }

  def "only a person has sessions: an admin service account's row in the session table is not one"() {
    given:
      def account = adminServiceAccount("Juad")
      def accountToken = legacyToken()
      login(account, accountToken, now)
      def personToken = RandomStringUtils.secure().nextAlphanumeric(36)
      login(dbSuperPerson, personToken, now)
    expect:
      authenticationSqlApi.findSession(accountToken) == null
      authenticationSqlApi.findSession(personToken).person.id.id == superuser
  }

  def "the migration moves an admin service account's tokens into legacy personal access tokens, newest first"() {
    given: "an account with two tokens, as a race between two resets can leave"
      def account = adminServiceAccount("Chago")
      def older = legacyToken()
      def newer = legacyToken()
      def olderSeen = now.minus(Duration.ofDays(3))
      def newerSeen = now.minus(Duration.ofHours(1))
      login(account, older, olderSeen)
      login(account, newer, newerSeen)
    and: "an archived account's token, and a person's session"
      def archived = adminServiceAccount("Uni", true)
      def archivedToken = legacyToken()
      login(archived, archivedToken, now)
      def session = RandomStringUtils.secure().nextAlphanumeric(36)
      login(dbSuperPerson, session, now)
    when:
      def moved = api.migrateAdminServiceAccountLogins()
      def tokens = tokensOf(account.id)
    then:
      moved >= 2
      tokens*.name == ['Migrated token', 'Migrated token (2)']
      tokens[0].tokenHash == AccessTokenFormat.INSTANCE.hash(newer)
      tokens[0].whenLastUsed == newerSeen
      tokens[1].tokenHash == AccessTokenFormat.INSTANCE.hash(older)
      tokens[1].whenLastUsed == olderSeen
      tokens.every {
        it.legacy && it.scopes == 'read full' && it.whenExpires == now.plus(Duration.ofDays(365)) &&
          it.tokenHint == '…' + (it.tokenHash == tokens[0].tokenHash ? newer : older).takeRight(4) &&
          it.organization.id == org.id && it.whenRevoked == null
      }
    and: "both are found as legacy tokens, and the session table holds sessions only"
      api.findActiveLegacy(newer, null).person.id.id == account.id
      api.findActiveLegacy(older, null).person.id.id == account.id
      loginsOf(account.id).isEmpty()
    and: "the archived account's token is dropped, not moved"
      loginsOf(archived.id).isEmpty()
      tokensOf(archived.id).isEmpty()
      api.findActiveLegacy(archivedToken, null) == null
    and: "people's sessions are left alone"
      authenticationSqlApi.findSession(session).person.id.id == superuser
    when: "it runs again"
      def again = api.migrateAdminServiceAccountLogins()
    then: "there is nothing left to move"
      again == 0
      tokensOf(account.id).size() == 2
  }

  def "a token an older server gave an account that already has tokens replaces them, as the reset that made it meant to"() {
    given: "an account whose token was moved, then reset by a server from before the move (a rollback, or a rolling upgrade)"
      def account = adminServiceAccount("Sirilak")
      def moved = legacyToken()
      login(account, moved, now.minus(Duration.ofDays(2)))
      api.migrateAdminServiceAccountLogins()
      def movedId = api.findActiveLegacy(moved, null).id
      def fromOlderServer = legacyToken()
      login(account, fromOlderServer, now)
    when: "a server on this version starts"
      def count = api.migrateAdminServiceAccountLogins()
    then: "the token the reset replaced no longer works, and the one it gave does"
      count == 1
      api.findActiveLegacy(moved, null) == null
      stored(movedId).whenRevoked == now
      api.findActiveLegacy(fromOlderServer, null).person.id.id == account.id
      loginsOf(account.id).isEmpty()
    and: "the revoked token's name is free again"
      tokensOf(account.id).findAll { it.whenRevoked == null }*.name == ['Migrated token']
  }

  def "an account an older server made after the move has its token moved on the next start"() {
    given:
      api.migrateAdminServiceAccountLogins()
      def account = adminServiceAccount("Keep Silent")
      def token = legacyToken()
      login(account, token, now)
    when:
      api.migrateAdminServiceAccountLogins()
    then:
      api.findActiveLegacy(token, null).person.id.id == account.id
      loginsOf(account.id).isEmpty()
  }

  def "a reset while the migration is moving the account's tokens leaves only the reset's token working"() {
    given: "other tests' tokens are moved already, so this account is the only one the migration locks"
      api.migrateAdminServiceAccountLogins()
      commit()
      def created = personSqlApi.createServicePerson("Kornaphat", superuser)
      def account = dbPerson(created.person.id.id)
      def old = legacyToken()
      login(account, old, now)
    and: "a clock that, the first time the migration reads it (with the account locked), resets the account from another server and gives it a moment"
      CreatedServicePerson reset = null
      def resetting = new Thread({ reset = personSqlApi.resetServicePersonToken(account.id) })
      def fired = new java.util.concurrent.atomic.AtomicBoolean()
      api.clock = new Clock() {
        java.time.ZoneId getZone() { ZoneOffset.UTC }
        Clock withZone(java.time.ZoneId zone) { this }
        Instant instant() {
          if (fired.compareAndSet(false, true)) {
            resetting.start()
            // with the account locked, the reset can't finish until the migration has
            resetting.join(1000)
          }
          now
        }
      }
    when:
      api.migrateAdminServiceAccountLogins()
      commit()
      resetting.join(10000)
    then: "the reset ran, and the token it replaced doesn't work"
      reset != null
      api.findActiveLegacy(old, null) == null
      api.findActive(created.token, null) == null
      api.findActive(reset.token, null).person.id.id == account.id
      tokensOf(account.id).count { it.whenRevoked == null } == 1
  }

  def "a reset locks the account before it revokes its tokens, the order archiving and the migration use"() {
    given:
      def created = personSqlApi.createServicePerson("Omu", superuser)
    when:
      List<String> sql
      LoggedSql.start()
      try {
        personSqlApi.resetServicePersonToken(created.person.id.id)
      } finally {
        sql = LoggedSql.stop()
      }
      def personLock = sql.findIndexOf { it.contains('from fh_person ') && it.contains('for update') }
      def revoke = sql.findIndexOf { it.contains('update fh_personal_access_token') && it.contains('when_revoked') }
    then:
      personLock >= 0
      revoke > personLock
  }

  def "without the token API, an admin service account is refused rather than given a token some other way"() {
    given:
      def withoutTokens = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi)
      def account = personSqlApi.createServicePerson("Uni", superuser)
    when:
      withoutTokens.createServicePerson("Chago Tofu", superuser)
    then:
      thrown(UnsupportedOperationException)
      peopleNamed("Chago Tofu") == 0
    when:
      withoutTokens.resetServicePersonToken(account.person.id.id)
    then:
      thrown(UnsupportedOperationException)
      api.findActive(account.token, null) != null
  }

  def "only a moved token is found as a legacy one"() {
    given:
      def created = personSqlApi.createServicePerson("Ormkorn", superuser)
    expect:
      api.findActive(created.token, null) != null
      api.findActiveLegacy(created.token, null) == null
  }

  def "an admin may give an admin service account a token with the scopes and expiry they choose, even in no group"() {
    given:
      def account = adminServiceAccount("Fiona")
      def expires = now.plus(Duration.ofDays(90))
    when:
      def created = api.createForAdminServiceAccount(account.id, "isaan pipeline", ['read', 'features'], expires)
      def found = api.findActive(created.token, null)
    then:
      AccessTokenFormat.INSTANCE.isWellFormed(created.token, AccessTokenKind.PERSONAL)
      found.person.id.id == account.id
      found.scopes == ['read', 'features'] as Set
      found.whenExpires == expires
      !found.ownerInAnyGroup
      created.legacy == false
  }

  def "a token an admin gives an admin service account lasts a month unless they say otherwise"() {
    given:
      def account = adminServiceAccount("Tofu")
    when:
      def created = api.createForAdminServiceAccount(account.id, "keep silent", ['read'], null)
    then:
      created.whenExpires.toInstant() == now.plus(Duration.ofDays(30))
  }

  def "a token made for an admin service account is still held to the token rules"() {
    given:
      def account = adminServiceAccount("Juad")
    when:
      api.createForAdminServiceAccount(account.id, "always wonder", scopes, expires == null ? null : now.plus(expires))
    then:
      thrown(refusal)
    where:
      scopes            | expires               | refusal
      ['read', 'juad']  | null                  | PersonalAccessTokenApi.UnknownScopeException
      ['read']          | Duration.ofDays(400)  | PersonalAccessTokenApi.InvalidExpiryException
      ['read']          | Duration.ofDays(-1)   | PersonalAccessTokenApi.InvalidExpiryException
  }

  def "a token made for an admin service account can't be one for a person"() {
    when:
      api.createForAdminServiceAccount(superuser, "lingling", ['read'], null)
    then:
      thrown(PersonalAccessTokenApi.NoGroupsException)
      tokensOf(superuser).isEmpty()
  }

  def "a listed token says whether it is a moved one"() {
    given:
      def account = adminServiceAccount("Char-siu")
      // moved first: a token moved after this one was made would come from a reset, which replaces it
      login(account, legacyToken(), now)
      api.migrateAdminServiceAccountLogins()
      def created = api.createForAdminServiceAccount(account.id, "omu&co")
    when:
      def listed = api.list(account.id, null, false)
    then:
      listed.find { it.id == created.id }.legacy == false
      listed.find { it.name == 'Migrated token' }.legacy == true
  }
}
