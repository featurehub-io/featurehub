package io.featurehub.db.services

import groovy.transform.CompileStatic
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

  def "a moved token's name doesn't clash with a token the account already has"() {
    given:
      def account = adminServiceAccount("Sirilak")
      def existing = api.createForAdminServiceAccount(account.id, "Migrated token")
      def token = legacyToken()
      login(account, token, now)
    when:
      api.migrateAdminServiceAccountLogins()
    then:
      tokensOf(account.id)*.name == ['Migrated token', 'Migrated token (2)']
      stored(existing.id).name == 'Migrated token'
      api.findActiveLegacy(token, null) != null
  }

  def "only a moved token is found as a legacy one"() {
    given:
      def created = personSqlApi.createServicePerson("Ormkorn", superuser)
    expect:
      api.findActive(created.token, null) != null
      api.findActiveLegacy(created.token, null) == null
  }
}
