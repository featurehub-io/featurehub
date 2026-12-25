package io.featurehub.db.services

import io.ebean.test.LoggedSql

import io.ebean.DB
import groovy.transform.CompileStatic
import io.featurehub.db.api.McpAccessGroup
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpCodeRedemption
import io.featurehub.db.api.McpEndReason
import io.featurehub.db.api.McpRefreshResult
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.McpSessionCheck
import io.featurehub.db.api.McpSkill
import io.featurehub.db.api.NewMcpPendingRequest
import io.featurehub.db.api.NewMcpSession
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbMcpSession
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbMcpAccessGroup
import io.featurehub.db.model.query.QDbMcpSession
import io.featurehub.db.model.DbMcpAuthCode
import io.featurehub.db.model.query.QDbMcpAuthCode
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.Portfolio
import io.featurehub.systemcfg.McpConfig

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * AI assistant connections: who may connect, what each call checks, and refreshing them.
 */
class McpSessionSpec extends Base2Spec {
  McpSessionSqlApi api
  PortfolioSqlApi portfolioSqlApi
  MovableClock clock

  static class MovableClock extends Clock {
    Instant now

    MovableClock(Instant now) { this.now = now }

    ZoneId getZone() { ZoneId.of('UTC') }

    Clock withZone(ZoneId zone) { this }

    Instant instant() { now }

    void move(Duration by) { now = now.plus(by) }
  }

  def setup() {
    clock = new MovableClock(Instant.now().truncatedTo(ChronoUnit.MILLIS))
    api = new McpSessionSqlApi(convertUtils)
    api.clock = clock
    // so a change to the settings is seen at once, without waiting for the cache
    api.policyCacheSeconds = 0
    portfolioSqlApi = new PortfolioSqlApi(db, convertUtils, archiveStrategy)
    commit()
  }

  def cleanup() {
    clearMcpConfig(org.id)
    clearAccessGroups(org.id)
    commit()
  }

  void commit() {
    db.currentTransaction()?.commitAndContinue()
  }

  @CompileStatic
  static void clearMcpConfig(UUID orgId) {
    new QDbSystemConfig().id.orgId.eq(orgId).id.key.startsWith('mcp.').delete()
  }

  @CompileStatic
  static void clearAccessGroups(UUID orgId) {
    new QDbMcpAccessGroup().organization.id.eq(orgId).delete()
  }

  @CompileStatic
  static DbMcpSession stored(UUID id) {
    return new QDbMcpSession().id.eq(id).findOne()
  }

  @CompileStatic
  static DbSystemConfig storedSetting(UUID orgId, String key) {
    return new QDbSystemConfig().id.orgId.eq(orgId).id.key.eq(key).findOne()
  }

  void setting(String key, String json) {
    def existing = storedSetting(org.id, key)
    def cfg = existing ?: new DbSystemConfig(key, org.id, null)
    cfg.value = json
    db.save(cfg)
    commit()
  }

  void access(String mode) {
    setting(McpConfig.cfg_access, "\"$mode\"")
  }

  DbPerson person(String name) {
    def p = new DbPerson.Builder().name(name).email("${ranName()}@kwong.example".toString())
      .personType(PersonType.PERSON).build()
    db.save(p)
    commit()
    return p
  }

  Portfolio portfolio() {
    return portfolioSqlApi.createPortfolio(new CreatePortfolio().name(ranName()).description('isaan'), Opts.empty(), superuser)
  }

  Group groupWith(Portfolio p, DbPerson... members) {
    def group = groupSqlApi.createGroup(p.id, new CreateGroup().name(ranName()), superPerson)
    groupSqlApi.systemAddPersonsToGroup(group.id, members*.id, Opts.empty())
    commit()
    return group
  }

  static McpClientInfo claude(String identifier = 'claude.ai') {
    return new McpClientInfo('https://claude.ai/oauth/mcp-client', 'Claude', identifier, 'claude.ai', true)
  }

  NewMcpSession connect(DbPerson who, String scope = McpScopes.FULL, McpClientInfo client = claude()) {
    return new NewMcpSession(who.id, org.id, client, scope, 'local', clock.instant())
  }

  def "nobody may connect until the organisation allows it"() {
    given:
      def ling = person('Ling Kwong')
      groupWith(portfolio(), ling)
    when:
      api.create(connect(ling))
    then:
      thrown(McpSessionApi.NoAccessException)
  }

  def "a new session locks the organisation, then the person: the order SCIM's directory group changes take them in"() {
    given:
      access('EVERYONE')
      def ling = person('Lingling Kwong')
      groupWith(portfolio(), ling)
    when:
      List<String> sql
      LoggedSql.start()
      try {
        api.create(connect(ling))
      } finally {
        sql = LoggedSql.stop()
      }
    then:
      def organisation = sql.findIndexOf { it.contains('from fh_organization') && it.contains('for update') }
      def person = sql.findIndexOf { it.contains('from fh_person') && it.contains('for update') }
      organisation >= 0
      person > organisation
  }

  def "with everyone allowed, a person in a group connects with what they asked for, and each call checks it"() {
    given:
      access('EVERYONE')
      def orm = person('Orm Kornaphat')
      groupWith(portfolio(), orm)
    when:
      def tokens = api.create(connect(orm, McpScopes.FULL))
      def check = api.check(tokens.accessToken, '10.0.0.1')
    then:
      tokens.accessToken.startsWith('fhm_')
      tokens.refreshToken.startsWith('fhmr_')
      tokens.scope == McpScopes.FULL
      check instanceof McpSessionCheck.Active
      with((check as McpSessionCheck.Active).session) {
        person.id.id == orm.id
        scope == McpScopes.FULL
        client.clientIdentifier == 'claude.ai'
      }
    and: "only hashes are stored"
      with(stored(tokens.sessionId)) {
        accessTokenHash != tokens.accessToken
        refreshTokenHash != tokens.refreshToken
        whenLastUsed == clock.instant()
        lastUsedIp == '10.0.0.1'
      }
  }

  def "someone in no group can't connect, even when everyone may"() {
    given:
      access('EVERYONE')
      def kwong = person('Kwong')
    when:
      api.create(connect(kwong))
    then:
      thrown(McpSessionApi.NoAccessException)
  }

  def "with groups chosen, only their members connect, with the highest scope among their groups"() {
    given:
      access('GROUPS')
      def p = portfolio()
      def ling = person('Ling')
      def orm = person('Orm')
      def sirilak = person('Sirilak')
      def readers = groupWith(p, ling, orm)
      def writers = groupWith(p, orm)
      groupWith(p, sirilak)
      api.replaceAccessGroups(org.id, [new McpAccessGroup(readers.id, 'read'), new McpAccessGroup(writers.id, 'full')],
        superuser)
      commit()
    expect:
      api.scopeCeiling(ling.id, org.id, api.policy(org.id)) == McpScopes.READ
      api.scopeCeiling(orm.id, org.id, api.policy(org.id)) == McpScopes.FULL
      api.scopeCeiling(sirilak.id, org.id, api.policy(org.id)) == null
    and: "asking for full in a read group gets read"
      api.create(connect(ling, McpScopes.FULL)).scope == McpScopes.READ
  }

  def "taking someone out of their group, or lowering its scope, applies on the next call"() {
    given:
      access('GROUPS')
      def p = portfolio()
      def ling = person('Ling')
      def group = groupWith(p, ling)
      api.replaceAccessGroups(org.id, [new McpAccessGroup(group.id, 'full')], superuser)
      commit()
      def tokens = api.create(connect(ling))
    when: "the group is lowered to read"
      api.replaceAccessGroups(org.id, [new McpAccessGroup(group.id, 'read')], superuser)
      commit()
      def lowered = api.check(tokens.accessToken, null)
    then:
      (lowered as McpSessionCheck.Active).session.scope == McpScopes.READ
      (lowered as McpSessionCheck.Active).session.grantedScope == McpScopes.FULL
    when: "they leave the group"
      groupSqlApi.deletePersonFromGroup(group.id, ling.id, Opts.empty())
      commit()
      def removed = api.check(tokens.accessToken, null)
    then:
      removed instanceof McpSessionCheck.Refused
      (removed as McpSessionCheck.Refused).reason == McpEndReason.POLICY_DENIED
  }

  def "an unknown, malformed or expired access token isn't a session"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def tokens = api.create(connect(ling))
    expect:
      api.check('fhm_kwong', null) instanceof McpSessionCheck.Unknown
      api.check(tokens.refreshToken, null) instanceof McpSessionCheck.Unknown
    when: "the access token's 30 minutes pass"
      clock.move(Duration.ofMinutes(31))
    then:
      api.check(tokens.accessToken, null) instanceof McpSessionCheck.Unknown
  }

  def "the allowlist applies to sessions already connected"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def tokens = api.create(connect(ling))
    when:
      setting(McpConfig.cfg_client_policy, '"ALLOWLIST"')
      setting(McpConfig.cfg_allowed_clients, '["chatgpt.com"]')
      def refused = api.check(tokens.accessToken, null)
    then:
      (refused as McpSessionCheck.Refused).reason == McpEndReason.POLICY_DENIED
      (api.refresh(tokens.refreshToken) as McpRefreshResult.Ended).reason == McpEndReason.POLICY_DENIED
    when:
      setting(McpConfig.cfg_allowed_clients, '["chatgpt.com", "claude.ai"]')
    then:
      api.check(tokens.accessToken, null) instanceof McpSessionCheck.Active
  }

  def "a skill switched off reaches sessions already connected, and switching it on again does too"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def tokens = api.create(connect(ling))
    expect:
      (api.check(tokens.accessToken, null) as McpSessionCheck.Active).session.policy.allowsSkill(McpSkill.STRATEGY_VALUES)
    when:
      setting(McpConfig.skillKey(McpSkill.STRATEGY_VALUES), 'false')
    then: "the session still works, but without the skill"
      !(api.check(tokens.accessToken, null) as McpSessionCheck.Active).session.policy.allowsSkill(McpSkill.STRATEGY_VALUES)
    when:
      setting(McpConfig.skillKey(McpSkill.STRATEGY_VALUES), 'true')
    then:
      (api.check(tokens.accessToken, null) as McpSessionCheck.Active).session.policy.allowsSkill(McpSkill.STRATEGY_VALUES)
  }

  def "a client nothing was verified about can't connect under an allowlist"() {
    given:
      access('EVERYONE')
      setting(McpConfig.cfg_client_policy, '"ALLOWLIST"')
      setting(McpConfig.cfg_allowed_clients, '["claude.ai"]')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
    when:
      api.create(connect(ling, McpScopes.READ, new McpClientInfo('https://kwong.example/x', 'Claude', null, '127.0.0.1', false)))
    then:
      thrown(McpSessionApi.NoAccessException)
  }

  def "a refresh gives new tokens, the old access token works for a minute, and the old refresh token only during a race"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def first = api.create(connect(ling))
    when:
      def refreshed = api.refresh(first.refreshToken)
      def second = (refreshed as McpRefreshResult.Refreshed).tokens
    then:
      second.sessionId == first.sessionId
      second.accessToken != first.accessToken
      api.check(second.accessToken, null) instanceof McpSessionCheck.Active
      api.check(first.accessToken, null) instanceof McpSessionCheck.Active
    and: "the same refresh token again, straight away, lost a race: nothing changes"
      api.refresh(first.refreshToken) instanceof McpRefreshResult.AlreadyRefreshed
      api.check(second.accessToken, null) instanceof McpSessionCheck.Active
    when: "a minute passes"
      clock.move(Duration.ofSeconds(61))
    then:
      api.check(first.accessToken, null) instanceof McpSessionCheck.Unknown
      api.check(second.accessToken, null) instanceof McpSessionCheck.Active
    when: "the old refresh token comes back later: someone has a copy, so the session ends"
      def replay = api.refresh(first.refreshToken)
    then:
      (replay as McpRefreshResult.Ended).reason == McpEndReason.REFRESH_REUSED
      (api.check(second.accessToken, null) as McpSessionCheck.Refused).reason == McpEndReason.REFRESH_REUSED
      (api.refresh(second.refreshToken) as McpRefreshResult.Ended).reason == McpEndReason.REFRESH_REUSED
      stored(first.sessionId).revokeReason == 'REFRESH_REUSED'
  }

  def "any refresh token used before, however long ago, ends the session when it comes back"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def first = api.create(connect(ling))
    when: "someone with a copy of the first refresh token refreshes twice"
      def second = (api.refresh(first.refreshToken) as McpRefreshResult.Refreshed).tokens
      def third = (api.refresh(second.refreshToken) as McpRefreshResult.Refreshed).tokens
      clock.move(Duration.ofSeconds(61))
    and: "the real client comes back with the first one"
      def replay = api.refresh(first.refreshToken)
    then:
      (replay as McpRefreshResult.Ended).reason == McpEndReason.REFRESH_REUSED
      (api.refresh(third.refreshToken) as McpRefreshResult.Ended).reason == McpEndReason.REFRESH_REUSED
      stored(first.sessionId).revokeReason == 'REFRESH_REUSED'
  }

  def "a refresh of a session revoked while it was refreshing says so, rather than to keep the tokens"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      // ends the session between the refresh's read and its update, as an admin could
      def racing = new McpSessionSqlApi(convertUtils) {
        UUID toEnd
        @Override
        McpPolicy policy(UUID organisationId) {
          if (toEnd != null) endNow(toEnd)
          return super.policy(organisationId)
        }
      }
      racing.clock = clock
      racing.policyCacheSeconds = 0
      def first = racing.create(connect(ling))
      racing.toEnd = first.sessionId
    when:
      def result = racing.refresh(first.refreshToken)
    then:
      (result as McpRefreshResult.Ended).reason == McpEndReason.REVOKED
  }

  @CompileStatic
  static void endNow(UUID sessionId) {
    new QDbMcpSession().id.eq(sessionId).whenRevoked.isNull().asUpdate()
      .set('whenRevoked', Instant.now()).set('revokeReason', 'REVOKED').update()
  }

  def "someone who must choose a new password, or isn't a person, can't connect, and a connection records the epochs"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      def orm = person('Orm')
      def sa = person('Abu Chicken Kwong')
      groupWith(portfolio(), ling, orm, sa)
      orm.passwordRequiresReset = true
      db.save(orm)
      sa.personType = PersonType.SERVICEACCOUNT
      db.save(sa)
      def organisation = db.find(DbOrganization, org.id)
      organisation.revocationEpoch = 7
      db.save(organisation)
      commit()
    when:
      api.create(connect(orm))
    then:
      thrown(McpSessionApi.NoAccessException)
    when:
      api.create(connect(sa))
    then:
      thrown(McpSessionApi.NoAccessException)
    when:
      def lings = api.create(connect(ling))
    then:
      stored(lings.sessionId).orgEpoch == 7
    cleanup:
      resetEpoch(org.id)
  }

  @CompileStatic
  static void resetEpoch(UUID orgId) {
    new QDbOrganization().id.eq(orgId).asUpdate().set('revocationEpoch', 0L).update()
  }

  DbMcpAuthCode unredeemedCode(DbPerson who) {
    def code = new DbMcpAuthCode()
    code.codeHash = UUID.randomUUID().toString().replace('-', '')
    code.person = who
    code.organization = db.find(DbOrganization, org.id)
    code.clientId = 'https://claude.ai/oauth/mcp-client'
    code.clientName = 'Claude'
    code.redirectHost = 'claude.ai'
    code.redirectVerified = true
    code.redirectUri = 'https://claude.ai/api/mcp/auth_callback'
    code.codeChallenge = 'always-wonder'
    code.scopes = McpScopes.FULL
    code.loginProvider = 'local'
    code.whenAuthenticated = clock.instant()
    code.whenExpires = clock.instant().plusSeconds(60)
    db.save(code)
    return code
  }

  @CompileStatic
  static boolean codeExists(String hash) {
    return new QDbMcpAuthCode().codeHash.eq(hash).exists()
  }

  def "a code from a login before a password reset, or before being archived, can't be exchanged afterwards"() {
    given:
      def ling = person('Ling')
      def orm = person('Orm')
      def lings = unredeemedCode(ling)
      def orms = unredeemedCode(orm)
      commit()
    when:
      new AuthenticationSqlApi(convertUtils).resetPassword(ling.id, 'keep-silent-1', superuser, false)
      archiveStrategy.archivePerson(orm)
    then:
      !codeExists(lings.codeHash)
      !codeExists(orms.codeHash)
  }

  def "an approval page opened before a password reset, or before being archived, can't approve anything afterwards"() {
    given: "Ling and Orm have each signed in and have the approval page open"
      def ling = person('Ling')
      def orm = person('Orm')
      def authorisation = new McpAuthorisationSqlApi()
      def client = new McpClientInfo('https://claude.ai/oauth/mcp-client', 'Claude', 'claude.ai', 'claude.ai', true)
      def signedIn = { DbPerson who ->
        def request = authorisation.createPending(new NewMcpPendingRequest(org.id, client,
          'https://claude.ai/api/mcp/auth_callback', 'always-wonder', McpScopes.FULL, null, null))
        assert authorisation.authenticated(request.id, who.id, 'local', Instant.now())
        return [id: request.id, consent: authorisation.newConsentToken(request.id)]
      }
      def lings = signedIn(ling)
      def orms = signedIn(orm)
      commit()
    when:
      def auth = new AuthenticationSqlApi(convertUtils)
      auth.resetPassword(ling.id, 'keep-silent-1', superuser, false)
      auth.replaceTemporaryPassword(ling.id, 'keep-silent-2')
      archiveStrategy.archivePerson(orm)
    then: "the pages opened before are no good"
      authorisation.approve(lings.id, ling.id, lings.consent, McpScopes.READ) == null
      authorisation.approve(orms.id, orm.id, orms.consent, McpScopes.READ) == null
      authorisation.pending(lings.id) == null
      authorisation.pending(orms.id) == null
    when: "Ling signs in with her new password"
      def again = signedIn(ling)
    then: "that page can approve"
      authorisation.approve(again.id, ling.id, again.consent, McpScopes.READ) != null
  }

  def "a code being exchanged as its person's password is reset, or they are archived, gets no session that lasts"() {
    given: "Ling and Orm have each approved an assistant, and it has just used its code"
      def authorisation = new McpAuthorisationSqlApi()
      def exchanging = { DbPerson who ->
        def client = new McpClientInfo('https://claude.ai/oauth/mcp-client', 'Claude', 'claude.ai', 'claude.ai', true)
        def request = authorisation.createPending(new NewMcpPendingRequest(org.id, client,
          'https://claude.ai/api/mcp/auth_callback', 'always-wonder', McpScopes.FULL, null, null))
        authorisation.authenticated(request.id, who.id, 'local', Instant.now())
        def code = authorisation.approve(request.id, who.id, authorisation.newConsentToken(request.id), McpScopes.READ)
        assert authorisation.redeem(code) instanceof McpCodeRedemption.Redeemed
        return code
      }
      def ling = person('Ling')
      def orm = person('Orm')
      def lings = exchanging(ling)
      def orms = exchanging(orm)
      commit()
    when: "before the exchange has made its session"
      def auth = new AuthenticationSqlApi(convertUtils)
      auth.resetPassword(ling.id, 'keep-silent-1', superuser, false)
      auth.replaceTemporaryPassword(ling.id, 'keep-silent-2')
      archiveStrategy.archivePerson(orm)
    then: "the exchange is told to end the session it goes on to make"
      !authorisation.codeGotSession(lings, UUID.randomUUID())
      !authorisation.codeGotSession(orms, UUID.randomUUID())
  }

  def "a refresh whose old token can't be remembered changes nothing, so the client can refresh again"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def first = api.create(connect(ling))
      // the test's transaction is committed and ended, so the refresh below runs in a transaction of its own: on
      // PostgreSQL a failed statement leaves its transaction unusable, and the schema change and its undoing must
      // not be rolled back with it
      DB.currentTransaction().commit()
    when: "remembering the retired refresh token fails"
      DB.sqlUpdate('ALTER TABLE fh_mcp_retired_refresh RENAME TO fh_mcp_retired_refresh_away').execute()
      api.refresh(first.refreshToken)
    then:
      thrown(Exception)
    when:
      DB.sqlUpdate('ALTER TABLE fh_mcp_retired_refresh_away RENAME TO fh_mcp_retired_refresh').execute()
      def again = api.refresh(first.refreshToken)
    then: "the tokens weren't rotated, so the same refresh token works"
      again instanceof McpRefreshResult.Refreshed
      api.check(first.accessToken, null) instanceof McpSessionCheck.Active
    cleanup:
      DB.sqlUpdate('ALTER TABLE IF EXISTS fh_mcp_retired_refresh_away RENAME TO fh_mcp_retired_refresh').execute()
  }

  def "a refresh token, current or just replaced, names the client its session was made for"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def first = api.create(connect(ling))
      def second = (api.refresh(first.refreshToken) as McpRefreshResult.Refreshed).tokens
    expect:
      api.refreshClient(second.refreshToken) == 'https://claude.ai/oauth/mcp-client'
      api.refreshClient(first.refreshToken) == 'https://claude.ai/oauth/mcp-client'
      api.refreshClient('fhmr_unknown') == null
  }

  def "two refreshes at once leave one working pair"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def first = api.create(connect(ling))
      // each refresh runs in a transaction of its own, which only sees what the test has committed
      commit()
      def pool = Executors.newFixedThreadPool(4)
      def start = new CountDownLatch(1)
    when:
      def results = (1..4).collect {
        pool.submit({ start.await(); api.refresh(first.refreshToken) } as Callable<McpRefreshResult>)
      }
      start.countDown()
      def done = results*.get()
      pool.shutdown()
      def winners = done.findAll { it instanceof McpRefreshResult.Refreshed }
    then:
      winners.size() == 1
      done.findAll { it instanceof McpRefreshResult.AlreadyRefreshed }.size() == 3
      api.check((winners[0] as McpRefreshResult.Refreshed).tokens.accessToken, null) instanceof McpSessionCheck.Active
  }

  def "a session ends at its hard expiry, and refreshing can't go past it"() {
    given:
      access('EVERYONE')
      setting(McpConfig.cfg_max_session_ttl, '"PT1H"')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def tokens = api.create(connect(ling))
    when:
      clock.move(Duration.ofMinutes(50))
      def refreshed = (api.refresh(tokens.refreshToken) as McpRefreshResult.Refreshed).tokens
    then: "the new access token lasts only to the hard expiry"
      refreshed.accessExpiresAt == stored(tokens.sessionId).hardExpiresAt
    when:
      clock.move(Duration.ofMinutes(11))
    then:
      (api.refresh(refreshed.refreshToken) as McpRefreshResult.Ended).reason == McpEndReason.EXPIRED
  }

  def "lowering the session limit ends sessions past it, and raising it again brings none back"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def old = api.create(connect(ling))
      clock.move(Duration.ofHours(3))
      def recent = api.create(connect(ling))
    when:
      setting(McpConfig.cfg_max_session_ttl, '"PT2H"')
      api.forgetPolicy()
      def ended = api.applyMaxSessionTtl(org.id, Duration.ofHours(2))
    then: "other sessions in the organisation may have ended too"
      ended >= 1
      stored(old.sessionId).revokeReason == 'EXPIRED'
      stored(recent.sessionId).hardExpiresAt == stored(recent.sessionId).whenCreated.plus(Duration.ofHours(2))
    when:
      setting(McpConfig.cfg_max_session_ttl, '"P1D"')
      api.forgetPolicy()
    then:
      (api.refresh(old.refreshToken) as McpRefreshResult.Ended).reason == McpEndReason.EXPIRED
      api.check(recent.accessToken, null) instanceof McpSessionCheck.Active
    when: "the lowered hard expiry stays lowered"
      clock.move(Duration.ofMinutes(121))
    then:
      (api.refresh(recent.refreshToken) as McpRefreshResult.Ended).reason == McpEndReason.EXPIRED
  }

  def "a lower limit applies to every check even before it is applied to the rows"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def tokens = api.create(connect(ling))
      clock.move(Duration.ofMinutes(20))
    when:
      setting(McpConfig.cfg_max_session_ttl, '"PT10M"')
      api.forgetPolicy()
    then:
      (api.check(tokens.accessToken, null) as McpSessionCheck.Refused).reason == McpEndReason.EXPIRED
  }

  def "a person who is archived, or must reset their password, can't use their session"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      def orm = person('Orm')
      groupWith(portfolio(), ling, orm)
      def lings = api.create(connect(ling))
      def orms = api.create(connect(orm))
    when:
      archiveStrategy.archivePerson(ling)
      orm.passwordRequiresReset = true
      db.save(orm)
      commit()
    then:
      (api.check(lings.accessToken, null) as McpSessionCheck.Refused).reason == McpEndReason.USER_DISABLED
      stored(lings.sessionId).revokeReason == 'USER_DISABLED'
      (api.check(orms.accessToken, null) as McpSessionCheck.Refused).reason == McpEndReason.USER_DISABLED
  }

  def "people end their own sessions; ending someone else's needs a superuser"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      def orm = person('Orm')
      groupWith(portfolio(), ling, orm)
      def lings = api.create(connect(ling))
    expect:
      !api.revoke(lings.sessionId, orm.id, orm.id)
      api.sessionsFor(ling.id)*.id == [lings.sessionId]
      api.liveSessions(org.id)*.id.contains(lings.sessionId)
      api.revoke(lings.sessionId, ling.id, ling.id)
      !api.revoke(lings.sessionId, ling.id, ling.id)
      (api.check(lings.accessToken, null) as McpSessionCheck.Refused).reason == McpEndReason.REVOKED
      !api.liveSessions(org.id)*.id.contains(lings.sessionId)
      api.sessionsFor(ling.id)[0].revokeReason == McpEndReason.REVOKED
  }

  def "a session of another organisation is neither listed nor ended here, even by a superuser"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def here = api.create(connect(ling))
      def elsewhere = api.create(connect(ling))
      def other = otherOrganisation()
      moveSession(elsewhere.sessionId, other)
      commit()
      // featurehub's own conversions expect one organisation, so this one is told which it serves
      def scoped = new McpSessionSqlApi(Stub(Conversions) { organizationId() >> org.id })
      scoped.clock = clock
      scoped.policyCacheSeconds = 0
    when:
      def listed = scoped.sessionsFor(ling.id)*.id
      def endedByOwner = scoped.revoke(elsewhere.sessionId, ling.id, ling.id)
      def endedBySuperuser = scoped.revoke(elsewhere.sessionId, superuser, null)
    then:
      listed == [here.sessionId]
      !endedByOwner
      !endedBySuperuser
      stored(elsewhere.sessionId).whenRevoked == null
      scoped.revoke(here.sessionId, superuser, null)
    cleanup:
      removeOrganisation(elsewhere.sessionId, other.id)
  }

  @CompileStatic
  static DbOrganization otherOrganisation() {
    def other = new DbOrganization.Builder().name('always wonder').build()
    other.save()
    return other
  }

  @CompileStatic
  static void moveSession(UUID sessionId, DbOrganization to) {
    def session = new QDbMcpSession().id.eq(sessionId).findOne()
    session.organization = to
    session.save()
  }

  @CompileStatic
  static void removeOrganisation(UUID sessionId, UUID orgId) {
    new QDbMcpSession().id.eq(sessionId).delete()
    new QDbOrganization().id.eq(orgId).delete()
  }

  def "access groups must be groups of this organisation, and an archived group no longer counts"() {
    given:
      access('GROUPS')
      def p = portfolio()
      def ling = person('Ling')
      def group = groupWith(p, ling)
    when:
      api.replaceAccessGroups(org.id, [new McpAccessGroup(UUID.randomUUID(), 'full')], superuser)
    then:
      thrown(McpSessionApi.UnknownGroupException)
    when:
      def saved = api.replaceAccessGroups(org.id, [new McpAccessGroup(group.id, 'full')], superuser)
    then:
      saved*.groupId == [group.id]
      saved[0].portfolioId == p.id
      api.scopeCeiling(ling.id, org.id, api.policy(org.id)) == McpScopes.FULL
    when:
      groupSqlApi.deleteGroup(group.id)
      commit()
    then:
      api.scopeCeiling(ling.id, org.id, api.policy(org.id)) == null
      api.accessGroups(org.id).isEmpty()
  }

  def "two replacements of the access groups at once end with one of them, never both"() {
    given:
      def first = groupWith(portfolio(), person('Ling'))
      def second = groupWith(portfolio(), person('Orm'))
      commit()
    when: "one replacement has written its group but not committed when another starts"
      api.replaceAccessGroups(org.id, [new McpAccessGroup(first.id, 'full')], superuser)
      def other = LockWaits.race(db) {
        api.replaceAccessGroups(org.id, [new McpAccessGroup(second.id, 'read')], superuser)
      }
    then: "the second waits for the first, rather than reading what was there before it"
      other.waited
    and: "the later one replaced the first, as it would one after the other"
      other.error == null
      api.accessGroups(org.id)*.groupId == [second.id]
    cleanup:
      clearAccessGroups(org.id)
      commit()
  }

  def "a session made while the cached settings still have a longer limit gets the limit stored now"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      // as on a server that hasn't heard of the change yet: the default limit is cached, and stays cached
      api.policyCacheSeconds = 3600
      api.forgetPolicy()
      api.policy(org.id).maxSessionTtl == McpPolicy.DEFAULT_MAX_SESSION_TTL
      setting(McpConfig.cfg_max_session_ttl, '"PT2H"')
    when:
      def made = api.create(connect(ling))
    then:
      stored(made.sessionId).hardExpiresAt == stored(made.sessionId).whenCreated.plus(Duration.ofHours(2))
      !stored(made.sessionId).accessExpiresAt.isAfter(stored(made.sessionId).hardExpiresAt)
    cleanup:
      api.forgetPolicy()
  }

  def "a session checked for another organisation is unknown, and its use isn't recorded"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def lings = api.create(connect(ling))
    when:
      def elsewhere = api.check(lings.accessToken, '10.1.1.3', UUID.randomUUID())
    then:
      elsewhere == McpSessionCheck.Unknown.INSTANCE
      stored(lings.sessionId).whenLastUsed == null
    when:
      def here = api.check(lings.accessToken, '10.1.1.4', org.id)
    then:
      here instanceof McpSessionCheck.Active
      stored(lings.sessionId).lastUsedIp == '10.1.1.4'
  }

  def "ended sessions are deleted once they are old enough"() {
    given:
      access('EVERYONE')
      def ling = person('Ling')
      groupWith(portfolio(), ling)
      def ended = api.create(connect(ling))
      def live = api.create(connect(ling))
      api.revoke(ended.sessionId, ling.id, null)
      commit()
    when:
      def deleted = api.deleteEndedBefore(clock.instant().plusSeconds(1), 1000)
    then:
      deleted >= 1
      stored(ended.sessionId) == null
      stored(live.sessionId) != null
  }
}
