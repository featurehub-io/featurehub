package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpCodeRedemption
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.NewMcpPendingRequest
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.model.query.QDbMcpAuthCode
import io.featurehub.db.model.query.QDbMcpPendingRequest
import io.featurehub.db.model.query.QDbMcpSigningKey
import io.featurehub.db.model.query.QDbOrganization

import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The authorisation server's state: a request waits on one login, is approved once with its consent token, and its
 * code is used once.
 */
class McpAuthorisationSqlApiSpec extends Base2Spec {
  McpAuthorisationSqlApi api
  McpSessionSpec.MovableClock clock
  static McpClientInfo claude = new McpClientInfo('fhc_ling', 'Claude', 'claude.ai', 'claude.ai', true)

  def setup() {
    clock = new McpSessionSpec.MovableClock(Instant.now().truncatedTo(ChronoUnit.MILLIS))
    api = new McpAuthorisationSqlApi()
    api.clock = clock
    db.currentTransaction()?.commitAndContinue()
  }

  def pending(String state = 'always-wonder') {
    return api.createPending(new NewMcpPendingRequest(org.id, claude, 'https://claude.ai/api/mcp/auth_callback',
      'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM', McpScopes.FULL, state, 'https://flags.kwong.example/mcp'))
  }

  def "a request handed out before it was kept is kept under its own id and expiry, once"() {
    given:
      def id = UUID.randomUUID()
      def expires = clock.instant().plusSeconds(300)
      def request = new NewMcpPendingRequest(org.id, claude, 'https://claude.ai/api/mcp/auth_callback',
        'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM', McpScopes.FULL, 'kwong-pastry', null, id, expires)
    when:
      def kept = api.createPending(request)
    then:
      kept.id == id
      kept.whenExpires == expires
      api.pending(id).state == 'kwong-pastry'
    when: "kept again, even once it has finished"
      api.finish(id)
      api.createPending(request)
    then:
      thrown(jakarta.persistence.PersistenceException)
  }

  def "a request waits on the login started for it, and then on nobody's"() {
    given:
      def request = pending()
    when:
      api.loginStarted(request.id, 'nonce-orm', null)
    then:
      api.pendingForLogin('nonce-orm', null).id == request.id
      api.pendingForLogin(null, 'ONELOGIN_orm') == null
    when: "a SAML login replaces it"
      api.loginStarted(request.id, null, 'ONELOGIN_orm')
    then:
      api.pendingForLogin('nonce-orm', null) == null
      api.pendingForLogin(null, 'ONELOGIN_orm').id == request.id
    when: "someone logs in"
      api.authenticated(request.id, superPerson.id.id, 'oauth2-google', clock.instant())
    then: "the login can't be used for it again"
      api.pendingForLogin(null, 'ONELOGIN_orm') == null
      api.pending(request.id).personId == superPerson.id.id
  }

  def "two people logging in for a request at once: the first to finish is the one it is for"() {
    given: "both logins found the request before either was recorded"
      def request = pending()
    when:
      def first = api.authenticated(request.id, superPerson.id.id, 'oauth2-google', clock.instant())
      def second = api.authenticated(request.id, UUID.randomUUID(), 'local', clock.instant())
    then:
      first
      !second
      api.pending(request.id).personId == superPerson.id.id
  }

  def "approving needs the latest consent token, and happens once"() {
    given:
      def request = pending()
      api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
      def first = api.newConsentToken(request.id)
      def second = api.newConsentToken(request.id)
    expect: "a page shown earlier can't approve"
      api.approve(request.id, superPerson.id.id, first, McpScopes.READ) == null
    and: "nor can someone else"
      api.approve(request.id, UUID.randomUUID(), second, McpScopes.READ) == null
    when:
      def code = api.approve(request.id, superPerson.id.id, second, McpScopes.READ)
    then:
      code != null
      api.approve(request.id, superPerson.id.id, second, McpScopes.READ) == null
      api.pending(request.id) == null
  }

  def "declining needs the latest consent token and the person it was shown to, and finishes the request once"() {
    given:
      def request = pending()
      api.authenticated(request.id, superPerson.id.id, 'local', Instant.now())
      def old = api.newConsentToken(request.id)
      def token = api.newConsentToken(request.id)
    expect: "nothing else finishes it"
      !api.decline(request.id, superPerson.id.id, old)
      !api.decline(request.id, UUID.randomUUID(), token)
      api.pending(request.id) != null
    and:
      api.decline(request.id, superPerson.id.id, token)
      api.pending(request.id) == null
      !api.decline(request.id, superPerson.id.id, token)
      api.approve(request.id, superPerson.id.id, token, McpScopes.READ) == null
  }

  def "nobody can get a consent token before someone has logged in"() {
    expect:
      api.newConsentToken(pending().id) == null
  }

  def "a code is used once; using it again says which session it got"() {
    given:
      def request = pending('juad')
      api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
      def code = api.approve(request.id, superPerson.id.id, api.newConsentToken(request.id), McpScopes.READ)
      def session = UUID.randomUUID()
    when:
      def first = api.redeem(code)
      api.codeGotSession(code, session)
    then:
      first instanceof McpCodeRedemption.Redeemed
      (first as McpCodeRedemption.Redeemed).grant.with {
        personId == superPerson.id.id && scope == McpScopes.READ && client.clientId == 'fhc_ling' &&
          redirectUri == 'https://claude.ai/api/mcp/auth_callback' && resource == 'https://flags.kwong.example/mcp' &&
          loginProvider == 'local'
      }
    when:
      def again = api.redeem(code)
    then:
      again instanceof McpCodeRedemption.Reused
      (again as McpCodeRedemption.Reused).sessionId == session
    and:
      api.redeem('not-a-code') == McpCodeRedemption.Unknown.INSTANCE
  }

  def "a code used again while its first exchange is still in progress makes that exchange end its session"() {
    given:
      def request = pending('fiona')
      api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
      def code = api.approve(request.id, superPerson.id.id, api.newConsentToken(request.id), McpScopes.READ)
    when: "the first exchange has used the code but not yet recorded its session"
      def first = api.redeem(code)
      def again = api.redeem(code)
    then:
      first instanceof McpCodeRedemption.Redeemed
      again instanceof McpCodeRedemption.Reused
      (again as McpCodeRedemption.Reused).sessionId == null
    and: "the first exchange is told, so it ends what it got"
      !api.codeGotSession(code, UUID.randomUUID())
    and: "a third use still says it was used"
      api.redeem(code) instanceof McpCodeRedemption.Reused
      (api.redeem(code) as McpCodeRedemption.Reused).sessionId == null
  }

  def "a code can be looked at without using it up, until it is used or expires"() {
    given:
      def request = pending('omu')
      api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
      def code = api.approve(request.id, superPerson.id.id, api.newConsentToken(request.id), McpScopes.READ)
      def expiring = pending('uni')
      api.authenticated(expiring.id, superPerson.id.id, 'local', clock.instant())
      def later = api.approve(expiring.id, superPerson.id.id, api.newConsentToken(expiring.id), McpScopes.READ)
    expect:
      api.peek(code).client.clientId == 'fhc_ling'
      api.peek(code).personId == superPerson.id.id
      api.redeem(code) instanceof McpCodeRedemption.Redeemed
      api.peek(code) == null
      api.peek('not-a-code') == null
    when:
      clock.move(Duration.ofSeconds(121))
    then:
      api.peek(later) == null
  }

  def "a code that wasn't exchanged in time is no good"() {
    given:
      def request = pending()
      api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
      def code = api.approve(request.id, superPerson.id.id, api.newConsentToken(request.id), McpScopes.READ)
    when:
      clock.move(Duration.ofSeconds(121))
    then:
      api.redeem(code) == McpCodeRedemption.Unknown.INSTANCE
  }

  def "a request that waits too long expires"() {
    given:
      def request = pending()
    when:
      clock.move(Duration.ofMinutes(11))
    then:
      api.pending(request.id) == null
      !api.loginStarted(request.id, 'nonce-fiona', null)
      !api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
  }

  def "a finished request can't go on"() {
    given:
      def request = pending()
    when:
      api.finish(request.id)
    then:
      api.pending(request.id) == null
  }

  def "there is always a signing key, the same one each time"() {
    expect:
      api.signingKeys().size() >= 1
      api.signingKeys().first().keyId == api.signingKeys().first().keyId
      api.signingKeys().first().secret.length >= 32
  }

  def "two servers that both found no signing key end up signing with the same one"() {
    given: "no key yet"
      new QDbMcpSigningKey().delete()
    when: "each makes the first key, having seen none"
      def ling = api.createFirstKey()
      def orm = new McpAuthorisationSqlApi().createFirstKey()
    then: "only one was kept, and both use it"
      ling.size() == 1
      orm*.keyId == ling*.keyId
      orm.first().secret == ling.first().secret
      api.signingKeys()*.keyId == ling*.keyId
  }

  def "a login a request waited on is still known once the request has expired, until it is used"() {
    given:
      def request = pending('omu-and-co')
      api.loginStarted(request.id, 'nonce-omu', null)
    expect: "an unknown login was never waited on"
      !api.waitedOnLogin('nonce-someone-else', null)
      !api.waitedOnLogin(null, null)
    when: "the request expires"
      clock.move(Duration.ofMinutes(11))
    then: "nothing waits on the login, but it was waited on"
      api.pendingForLogin('nonce-omu', null) == null
      api.waitedOnLogin('nonce-omu', null)
  }

  def "a SAML login a request waited on is known too, and still is once used, but can't be used again"() {
    given:
      def request = pending('chago')
      api.loginStarted(request.id, null, 'ONELOGIN_chago')
    expect:
      api.waitedOnLogin(null, 'ONELOGIN_chago')
    when: "someone signs in with it"
      api.authenticated(request.id, superPerson.id.id, 'kwong-saml', clock.instant())
    then:
      api.waitedOnLogin(null, 'ONELOGIN_chago')
      api.pendingForLogin(null, 'ONELOGIN_chago') == null
  }

  def "a login that finishes just after it was replaced leaves the one that replaced it known, not an ordinary login"() {
    given: "the first login has come back and found the request"
      def request = pending('abu-chicken-kwong')
      api.loginStarted(request.id, 'nonce-abu', null)
      assert api.pendingForLogin('nonce-abu', null).id == request.id
    when: "a second is started before the first is recorded"
      api.loginStarted(request.id, 'nonce-kwong', null)
      api.authenticated(request.id, superPerson.id.id, 'oauth2-google', clock.instant())
    then: "when the second comes back it can't carry the request on, and isn't an ordinary login"
      api.pendingForLogin('nonce-kwong', null) == null
      api.waitedOnLogin('nonce-kwong', null)
      api.waitedOnLogin('nonce-abu', null)
  }

  def "a login replaced by another one is still known as one a request waited on, and can't carry it on"() {
    given: "Ling starts signing in with Google"
      def request = pending('kwong-pastry')
      api.loginStarted(request.id, first, firstSaml)
    when: "and then, for the same request, starts again"
      api.loginStarted(request.id, 'nonce-second', null)
    then: "the request waits on the second login only"
      api.pendingForLogin(first, firstSaml) == null
      api.pendingForLogin('nonce-second', null).id == request.id
    and: "but the first is still not an ordinary login"
      api.waitedOnLogin(first, firstSaml)
    when: "the second signs her in"
      api.authenticated(request.id, superPerson.id.id, 'oauth2-google', clock.instant())
    then: "the first still isn't an ordinary login"
      api.waitedOnLogin(first, firstSaml)
      api.pendingForLogin(first, firstSaml) == null
    where:
      first         | firstSaml
      'nonce-first' | null
      null          | 'ONELOGIN_first'
  }

  def "a login that couldn't start replaces nothing"() {
    given:
      def request = pending('tofu')
      api.loginStarted(request.id, 'nonce-tofu', null)
      api.finish(request.id)
      def before = new QDbMcpPendingRequest().findCount()
    expect:
      !api.loginStarted(request.id, 'nonce-char-siu', null)
      !api.loginStarted(UUID.randomUUID(), 'nonce-char-siu', null)
      new QDbMcpPendingRequest().findCount() == before
      !api.waitedOnLogin('nonce-char-siu', null)
  }

  def "an endless run of logins started for one request is refused, and the last one accepted still works"() {
    given:
      def request = pending('juad')
      def before = new QDbMcpPendingRequest().findCount()
    when:
      def started = (1..30).collect { api.loginStarted(request.id, "nonce-juad-${it}".toString(), null) }
    then: "the first, and as many replacements as are allowed"
      started.count { it } == 1 + 10
      started.take(11).every { it }
      new QDbMcpPendingRequest().findCount() == before + 10
    and: "the request still waits on the last that was, and every one before is known"
      api.pendingForLogin('nonce-juad-11', null).id == request.id
      (1..11).every { api.waitedOnLogin("nonce-juad-${it}".toString(), null) }
      !api.waitedOnLogin('nonce-juad-12', null)
    when: "another request"
      def other = pending('fwend')
    then: "has its own"
      api.loginStarted(other.id, 'nonce-fwend-1', null)
      api.loginStarted(other.id, 'nonce-fwend-2', null)
  }

  private McpSessionCleanup cleaner(int retainDays) {
    def cleanup = new McpSessionCleanup(new McpSessionSqlApi(convertUtils))
    cleanup.clock = clock
    cleanup.retainDays = retainDays
    return cleanup
  }

  @CompileStatic
  private static int kept(String state) {
    return new QDbMcpPendingRequest().state.eq(state).findCount()
  }

  @CompileStatic
  private static boolean codeKept(String code) {
    return new QDbMcpAuthCode().codeHash.eq(AccessTokenFormat.INSTANCE.hash(code)).exists()
  }

  private String approved(String state) {
    def request = pending(state)
    api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
    return api.approve(request.id, superPerson.id.id, api.newConsentToken(request.id), McpScopes.READ)
  }

  def "sign-ins that never became a connection go a day after they expire, however many, whatever is kept"() {
    given: "more expired requests than one batch"
      (1..2100).each { pending('isaan') }
      def unused = approved('uni')
      clock.move(Duration.ofHours(20))
      pending('khon-kaen')
    when: "they expired less than a day ago"
      cleaner(retainDays).cleanUp()
    then:
      kept('isaan') == 2100
    when:
      clock.move(Duration.ofHours(5))
      cleaner(retainDays).cleanUp()
    then:
      kept('isaan') == 0
      !codeKept(unused)
    and: "one that expired since is still known"
      kept('khon-kaen') == 1
    where:
      retainDays << [0, 30]
  }

  def "a code that got a connection is kept with it, so using the code again still ends it"() {
    given:
      def code = approved('abu')
      def session = UUID.randomUUID()
      api.redeem(code)
      api.codeGotSession(code, session)
    when: "long after"
      clock.move(Duration.ofDays(40))
      cleaner(30).cleanUp()
      def again = api.redeem(code)
    then:
      again instanceof McpCodeRedemption.Reused
      (again as McpCodeRedemption.Reused).sessionId == session
  }

  def "sign-ins that can't be cleaned up don't stop ended connections from being, or the job"() {
    given:
      def sessions = Mock(McpSessionApi)
      def cleanup = new McpSessionCleanup(sessions)
    when:
      def deleted = cleanup.cleanUp()
    then:
      1 * sessions.deleteExpiredSignIns(_, _) >> { throw new IllegalStateException('tofu') }
      1 * sessions.deleteEndedBefore(_, _) >> 3
      deleted == 3
  }

  def "an approval waits for a change that holds the organisation, before it locks anything itself"() {
    given:
      def request = pending('char-siu')
      api.authenticated(request.id, superPerson.id.id, 'local', clock.instant())
      def token = api.newConsentToken(request.id)
      db.currentTransaction()?.commitAndContinue()
    when:
      lockOrganisation(org.id)
      def approval = LockWaits.race(db, { api.approve(request.id, superPerson.id.id, token, McpScopes.READ) })
    then:
      approval.waited
      approval.error == null
      codeKept(approval.value as String)
  }

  @CompileStatic
  private static void lockOrganisation(UUID id) {
    new QDbOrganization().id.eq(id).forUpdate().findOne()
  }
}
