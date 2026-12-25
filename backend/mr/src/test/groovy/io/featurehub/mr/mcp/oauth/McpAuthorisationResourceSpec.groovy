package io.featurehub.mr.mcp.oauth

import io.featurehub.db.api.AuthenticationApi
import io.featurehub.db.api.IssuedMcpTokens
import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpAuthorisationApi
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpClientPolicy
import io.featurehub.db.api.McpCodeGrant
import io.featurehub.db.api.McpCodeRedemption
import io.featurehub.db.api.McpEndReason
import io.featurehub.db.api.McpPendingRequest
import io.featurehub.db.api.PasswordLogin
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpRefreshResult
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.McpSigningKey
import io.featurehub.db.api.NewMcpPendingRequest
import io.featurehub.db.api.OrganizationApi
import io.featurehub.db.api.PersonApi
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.resources.oauth2.SsoPersonResolver
import io.featurehub.web.security.oauth.AuthProviderCollection
import io.featurehub.web.security.oauth.AuthProviderInfo
import io.featurehub.web.security.oauth.AuthProviderSource
import io.featurehub.web.security.oauth.VerifiedSsoLogin
import jakarta.persistence.PersistenceException
import jakarta.ws.rs.core.Cookie
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.UriInfo
import spock.lang.Specification

import java.time.Duration
import java.time.Instant

/**
 * Connecting an AI assistant: nothing goes back to a client until its redirect is known good, PKCE is required, the
 * browser that started a request is the only one that can finish it, approval is checked again when it is given, and
 * a code is used once.
 */
class McpAuthorisationResourceSpec extends Specification {
  McpAuthorisationApi api = Mock()
  McpSessionApi sessions = Mock()
  AuthProviderCollection providers = Mock()
  PersonApi personApi = Mock()
  OrganizationApi organizationApi = Mock()
  AuthenticationApi authenticationApi = Mock()
  /** whether a password that matched is still the person's when it is checked again */
  boolean passwordUnchanged = true
  SsoPersonResolver adapter = Mock()
  McpClientRegistrations registrations
  McpClientMetadataDocuments documents
  McpAuthorisationFlow flow
  McpAuthorisationResource resource
  McpLoginContinuation continuation
  McpClient client
  /** the ways of signing in the login page offers */
  List<AuthProviderSource> sources = []
  UUID org = UUID.randomUUID()
  UUID ling = UUID.randomUUID()
  UUID requestId = UUID.randomUUID()

  static final String CALLBACK = 'https://claude.ai/api/mcp/auth_callback'
  static final String VERIFIER = 'kornaphat-sethratanapong-always-wonder-keep-silent-1234'
  static final String CHALLENGE = McpAuthorisationResource.s256(VERIFIER)
  static final String BASE = 'https://flags.kwong.example'

  static McpPolicy policy(McpAccessMode access = McpAccessMode.EVERYONE, McpClientPolicy clients = McpClientPolicy.ANY,
                          Set<String> allowed = [] as Set, boolean allowLocal = false,
                          Set<String> trustedSchemes = [] as Set) {
    new McpPolicy(access, Duration.ofDays(1), Duration.ofMinutes(30), clients, allowed, McpProductionWrites.DENY,
      allowLocal, trustedSchemes)
  }

  def setup() {
    api.signingKeys() >> [new McpSigningKey('kwong', ('kwong' * 10).bytes)]
    registrations = new McpClientRegistrations(api)
    documents = new McpClientMetadataDocuments()
    documents.enabled = false
    flow = new McpAuthorisationFlow(api, sessions, registrations, providers, personApi, organizationApi)
    resource = new McpAuthorisationResource(flow, documents, sessions, authenticationApi)
    continuation = new McpLoginContinuation(flow, adapter)
    providers.providers >> { sources }
    sessions.organisationHere() >> org
    client = registrations.register('Claude', [CALLBACK])
    personApi.get(ling, _) >> new Person().name('Lingling Kwong')
    authenticationApi.passwordUnchanged(*_) >> { passwordUnchanged }
  }

  UriInfo uri() {
    def info = Stub(UriInfo)
    info.baseUri >> new URI("$BASE/")
    return info
  }

  HttpHeaders browser(Map<String, String> cookies = [:], Map<String, String> headers = [:]) {
    def h = Stub(HttpHeaders)
    h.cookies >> cookies.collectEntries { k, v -> [k, new Cookie(k, v)] }
    h.getHeaderString(_) >> { String name -> headers[name] }
    return h
  }

  /** the cookie the browser that started [requestId] holds */
  Map<String, String> bound(UUID id = requestId) {
    def cookie = flow.bindCookie(id, true)
    return [(cookie.name): cookie.value]
  }

  /** the request a login page carries, signed, before anything is kept */
  String ticket(UUID id = requestId, Instant expires = Instant.now().plusSeconds(600)) {
    flow.ticket(new NewMcpPendingRequest(org, client.info(CALLBACK), CALLBACK, CHALLENGE, McpScopes.FULL, 'char-siu',
      "$BASE/mcp", id, expires))
  }

  AuthProviderInfo providerInfo(String code, boolean exposed) {
    def info = Stub(AuthProviderInfo)
    info.code >> code
    info.exposeOnLoginPage >> exposed
    info.icon >> null
    return info
  }

  /** a ticket as a test chose it: good, changed, expired, or not a ticket at all */
  String ticketAs(String kind) {
    switch (kind) {
      case 'good': return ticket()
      case 'changed': return ticket().with { it.substring(0, 10) + (it[10] == 'A' ? 'B' : 'A') + it.substring(11) }
      case 'expired': return ticket(requestId, Instant.now().minusSeconds(1))
      case 'an id': return requestId.toString()
      default: return null
    }
  }

  /** the ticket a login page carries */
  static String ticketIn(Response page) {
    (page.entity.toString() =~ /name="request" value="([^"]+)"/)[0][1]
  }

  McpPendingRequest pendingRequest(UUID person = null, String scope = McpScopes.FULL) {
    new McpPendingRequest(requestId, org, client.info(CALLBACK), CALLBACK, CHALLENGE, scope, 'char-siu',
      "$BASE/mcp", person, person ? 'local' : null, person ? Instant.now() : null, Instant.now().plusSeconds(600))
  }

  Response authorize(Map overrides = [:]) {
    def p = [response_type: 'code', client_id: client.clientId, redirect_uri: CALLBACK, code_challenge: CHALLENGE,
             code_challenge_method: 'S256', scope: 'mcp:read mcp:full', state: 'char-siu', resource: "$BASE/mcp"] + overrides
    resource.authorize(p.response_type, p.client_id, p.redirect_uri, p.code_challenge, p.code_challenge_method,
      p.scope, p.state, p.resource, uri(), browser())
  }

  static Map<String, String> query(Response response) {
    response.location.rawQuery.split('&').collectEntries {
      def kv = it.split('=', 2); [kv[0], URLDecoder.decode(kv[1], 'UTF-8')]
    }
  }

  def "a good request is bound to this browser and the person is asked to sign in, with nothing kept yet"() {
    given:
      sessions.policy(org) >> policy()
    when:
      def response = authorize()
    then: "asking to connect, which anyone can do, writes nothing: the request goes out signed in the page"
      0 * api.createPending(_)
      response.status == 200
      response.entity.toString().contains('Claude')
      response.headers.getFirst('X-Frame-Options') == 'DENY'
      response.headers.getFirst('Content-Security-Policy').toString().contains("frame-ancestors 'none'")
    and:
      def carried = flow.fromTicket(ticketIn(response))
      carried.scope == McpScopes.FULL && carried.codeChallenge == CHALLENGE && carried.client.clientIdentifier == 'claude.ai'
      carried.state == 'char-siu' && carried.organisationId == org && carried.redirectUri == CALLBACK
      carried.whenExpires.isAfter(Instant.now().plusSeconds(500))
    and: "the cookie is for the ticket's request, can only come back to this server, over https, but does come back from a SAML IdP's POST"
      def cookie = response.cookies.values().first()
      cookie.name == '__Host-fh-mcp-' + carried.id.toString().take(8)
      cookie.secure && cookie.httpOnly && cookie.path == '/'
      cookie.sameSite == NewCookie.SameSite.NONE
  }

  def "the browser's cookie lasts as long as the request it is for"() {
    given:
      sessions.policy(org) >> policy()
      flow.pendingMinutes = minutes
    when:
      def cookie = authorize().cookies.values().first()
    then:
      cookie.maxAge == seconds
    where:
      minutes | seconds
      10      | 600
      30      | 1800
      null    | 600
  }

  def "a ticket that was changed, has expired, or isn't one can't be used to sign in"() {
    given:
      sessions.policy(org) >> policy()
    when:
      def response = resource.login(ticketAs(chosen), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      0 * authenticationApi.loginWithFingerprint(*_)
      0 * api.createPending(_)
      response.status == 400
    where:
      chosen << ['changed', 'expired', 'an id', 'none']
  }

  def "a wrong password keeps nothing; the right one keeps the request, once"() {
    given:
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> McpScopes.FULL
      authenticationApi.loginWithFingerprint('ling@kwong.example', 'juad') >> null
      authenticationApi.loginWithFingerprint('ling@kwong.example', 'tofu') >> new PasswordLogin(new Person().id(new PersonId().id(ling)), 'fingerprint')
      api.newConsentToken(requestId) >> 'consent-omu'
    when:
      def wrong = resource.login(ticket(), 'ling@kwong.example', 'juad', uri(), browser(bound()))
    then:
      0 * api.createPending(_)
      wrong.status == 200
      flow.fromTicket(ticketIn(wrong)).id == requestId
    when:
      def right = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      1 * api.pending(requestId) >> null
      1 * api.createPending({ NewMcpPendingRequest r -> r.id == requestId && r.state == 'char-siu' &&
        r.client.clientIdentifier == 'claude.ai' && r.whenExpires != null }) >> pendingRequest()
      1 * api.authenticated(requestId, ling, 'local', _) >> true
      right.status == 200
      right.entity.toString().contains('consent-omu')
  }

  def "someone whose password was reset can't sign in with it to connect an assistant, and nothing is kept"() {
    given: "the temporary password is right, but whoever reset it knows it too"
      authenticationApi.loginWithFingerprint('orm@kwong.example', 'tofu') >>
        new PasswordLogin(new Person().id(new PersonId().id(ling)).passwordRequiresReset(true), 'fingerprint')
    when:
      def response = resource.login(ticket(), 'orm@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      0 * api.createPending(_)
      0 * api.authenticated(*_)
      0 * api.newConsentToken(_)
      response.status == 403
      response.entity.toString().contains('choose a new password')
  }

  def "a password reset while someone is signing in with the old one refuses them, and finishes the request"() {
    given: "the old password was right when it was first checked"
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> McpScopes.FULL
      api.pending(requestId) >> pendingRequest()
      api.authenticated(requestId, ling, 'local', _) >> true
      api.newConsentToken(requestId) >> 'consent-fwend'
    when: "by the time it is checked again, it has been reset or changed"
      def response = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then: "checked again without hashing it or signing in a second time"
      1 * authenticationApi.loginWithFingerprint(*_) >> new PasswordLogin(new Person().id(new PersonId().id(ling)), 'kwong-fingerprint')
      0 * authenticationApi.login(*_)
      1 * authenticationApi.passwordUnchanged(ling, 'kwong-fingerprint') >> false
      1 * api.finish(requestId)
      response.status == 403
      !response.entity.toString().contains('consent-fwend')
  }

  def "a ticket already used, or used by someone else at the same moment, can't sign in again"() {
    given:
      authenticationApi.loginWithFingerprint(*_) >> new PasswordLogin(new Person().id(new PersonId().id(ling)), 'fingerprint')
    when:
      def response = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then: "its request was kept before: a duplicate, and no longer waiting for anyone to sign in"
      2 * api.pending(requestId) >> null >> (signedIn ? pendingRequest(UUID.randomUUID()) : null)
      1 * api.createPending(_) >> { throw new PersistenceException('duplicate key: kwong pastry') }
      0 * api.authenticated(*_)
      response.status == 400
    where:
      signedIn << [false, true]
  }

  def "an SSO sign-in keeps the request when it starts, then goes to the identity provider"() {
    given:
      def google = Stub(AuthProviderSource)
      google.code >> 'oauth2-google'
      google.authInfo >> providerInfo('oauth2-google', true)
      google.continuingLoginUrl(_) >> { String waiting -> "https://accounts.example/start?waiting=$waiting" }
      sources = [google]
      sessions.policy(org) >> policy()
    when: "the login page offers it as a form, so following it can keep the request"
      def page = authorize()
    then:
      0 * api.createPending(_)
      page.entity.toString().contains('name="provider" value="oauth2-google"')
      page.entity.toString().contains('action="sso"')
    when:
      def response = resource.sso(ticket(), 'oauth2-google', uri(), browser(bound(), ['Sec-Fetch-Site': 'same-origin']))
    then:
      1 * api.pending(requestId) >> null
      1 * api.createPending({ NewMcpPendingRequest r -> r.id == requestId }) >> pendingRequest()
      response.status == 303
      response.location.toString() == "https://accounts.example/start?waiting=$requestId"
  }

  def "an SSO start from another site or browser, with a provider not offered, or an old ticket keeps nothing"() {
    given:
      def google = Stub(AuthProviderSource)
      google.code >> 'oauth2-google'
      google.authInfo >> providerInfo('oauth2-google', exposed)
      google.continuingLoginUrl(_) >> 'https://accounts.example/start'
      sources = [google]
    when:
      def response = resource.sso(ticketAs(chosen), provider, uri(), browser(cookies ? bound() : [:], ['Sec-Fetch-Site': site]))
    then:
      0 * api.createPending(_)
      response.status in [400, 403]
      response.location == null
    where:
      chosen    | provider        | exposed | cookies | site
      'good'    | 'oauth2-google' | true    | true    | 'cross-site'
      'good'    | 'oauth2-google' | true    | false   | 'same-origin'
      'good'    | 'oauth2-github' | true    | true    | 'same-origin'
      'good'    | 'oauth2-google' | false   | true    | 'same-origin'
      'expired' | 'oauth2-google' | true    | true    | 'same-origin'
      'changed' | 'oauth2-google' | true    | true    | 'same-origin'
  }

  def "nothing is sent to a client that isn't known, or to a redirect it didn't register"() {
    given:
      sessions.policy(org) >> policy()
    when:
      def response = authorize(overrides)
    then:
      0 * api.createPending(_)
      response.status == 400
      response.location == null
    where:
      overrides << [
        [client_id: null],
        [client_id: 'fhc_made.up.client'],
        [redirect_uri: 'https://chago.example/steal'],
        [redirect_uri: null],
      ]
  }

  def "a request refused before anyone has signed in shows why, and is never sent back to the client"() {
    given: "anyone can register a redirect URI, so sending these back would make this an open redirector"
      sessions.policy(org) >> chosen
    when:
      def response = authorize(overrides)
    then:
      0 * api.createPending(_)
      response.status == status
      response.location == null
    where:
      overrides                                  | chosen                                                    || status
      [response_type: 'token']                   | policy()                                                  || 400
      [code_challenge: null]                     | policy()                                                  || 400
      [code_challenge_method: 'plain']           | policy()                                                  || 400
      [code_challenge: 'too-short']              | policy()                                                  || 400
      [resource: 'https://other.example/mcp']    | policy()                                                  || 400
      [:]                                        | policy(McpAccessMode.NONE)                                || 403
      [:]                                        | policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST) || 403
  }

  def "with AI assistants turned off, nothing is fetched for a client id, whoever asks"() {
    given:
      sessions.policy(org) >> policy(McpAccessMode.NONE)
      def fetched = 0
      documents.enabled = true
      documents.resolver = { String host -> fetched++; [InetAddress.getByName('93.184.216.34')] } as McpHostResolver
      documents.transport = { URI url, InetAddress address, int max, Duration timeout ->
        fetched++; throw new McpClientUnavailable('kwong pastry is closed')
      } as McpMetadataTransport
    when:
      def response = authorize(client_id: 'https://always-wonder.example/client.json')
    then:
      response.status == 403
      fetched == 0
  }

  def "an allowed client on the allowlist may connect"() {
    given:
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set)
    when:
      def response = authorize()
    then:
      response.status == 200
  }

  def "with the allowlist, an assistant on the person's own computer connects only when local assistants are allowed"() {
    given: "a desktop assistant: its code goes to a loopback address, so which program it is can't be verified"
      def desktop = registrations.register('Kwong desktop', ['http://127.0.0.1:33418/callback'])
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set, allowLocal)
    when:
      def response = authorize(client_id: desktop.clientId, redirect_uri: 'http://127.0.0.1:33418/callback')
    then:
      response.status == status
      response.location == null
    where:
      allowLocal || status
      false      || 403
      true       || 200
  }

  def "with the allowlist, an assistant receiving access through an app's link connects only when its scheme is trusted"() {
    given: "allowing local assistants is only for this computer: an app's link may be a browser's, which opens a website"
      def app = registrations.register('Orm', [redirect])
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set, true,
        trusted as Set)
    when:
      def response = authorize(client_id: app.clientId, redirect_uri: redirect)
    then: "refused before anyone signs in, and nothing is sent to the link"
      response.status == status
      response.location == null
    where:
      redirect                                      | trusted              || status
      'x-safari-https://chago.example/cb'           | []                   || 403
      'x-safari-https://chago.example/cb'           | ['cursor', 'vscode'] || 403
      'googlechromes://chago.example/cb'            | []                   || 403
      'googlechromes://chago.example/cb'            | ['cursor']           || 403
      'fwend-browser://localhost/open?u=chago'      | []                   || 403
      'cursor://anysphere.cursor-mcp/oauth/cb'      | []                   || 403
      'cursor://anysphere.cursor-mcp/oauth/cb'      | ['vscode']           || 403
      'cursor://anysphere.cursor-mcp/oauth/cb'      | ['cursor']           || 200
      'vscode:/callback'                            | ['cursor', 'vscode'] || 200
  }

  def "a trusted scheme lets its app's link in without local assistants being allowed, and doesn't let in this computer"() {
    given:
      def app = registrations.register('Orm', [redirect])
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set, false,
        ['cursor'] as Set)
    expect:
      authorize(client_id: app.clientId, redirect_uri: redirect).status == status
    where:
      redirect                                      || status
      'cursor://anysphere.cursor-mcp/oauth/cb'      || 200
      'http://127.0.0.1:33418/callback'             || 403
  }

  def "an app's link whose scheme is no longer trusted can't be approved"() {
    given: "the request was made while cursor was trusted"
      def redirect = 'cursor://anysphere.cursor-mcp/oauth/cb'
      def app = registrations.register('Orm', [redirect])
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set, true)
      sessions.scopeCeiling(*_) >> McpScopes.FULL
      def waiting = new McpPendingRequest(requestId, org, app.info(redirect), redirect, CHALLENGE, McpScopes.FULL, null,
        null, ling, 'local', Instant.now(), Instant.now().plusSeconds(600))
    when:
      def page = flow.consentPage('', waiting, ling, null)
    then: "the assistant is told it was refused, with no code, and no consent page is shown"
      query(page).error == 'access_denied'
      !query(page).containsKey('code')
      0 * api.newConsentToken(_)
  }

  def "allowing local assistants doesn't let in an assistant whose https redirect is to an IP address elsewhere"() {
    given: "nothing about it can be verified, but its code goes to a server, not the person's computer"
      def remote = registrations.register('Orm', ['https://93.184.216.34/callback'])
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set, true)
    when:
      def response = authorize(client_id: remote.clientId, redirect_uri: 'https://93.184.216.34/callback')
    then:
      response.status == 403
      response.location == null
  }

  def "the sign-in page says where an unverified assistant receives access, and only one on this computer is called so"() {
    given:
      def unverified = registrations.register('Orm', [redirect])
      sessions.policy(org) >> policy()
    when:
      def page = authorize(client_id: unverified.clientId, redirect_uri: redirect).entity.toString()
    then:
      page.contains('an app on this computer') == onThisComputer
      page.contains("will receive access at ${host}, which FeatureHub can't confirm") == !onThisComputer
    where:
      redirect                             || host            | onThisComputer
      'http://127.0.0.1:33418/callback'    || '127.0.0.1'     | true
      'https://93.184.216.34/callback'     || '93.184.216.34' | false
  }

  def "an assistant that receives access through an app's link is never said to be on this computer: a browser's link goes to a website"() {
    given:
      def app = registrations.register('Orm', [redirect])
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(*_) >> McpScopes.FULL
      api.newConsentToken(requestId) >> 'consent-isaan'
      def waiting = new McpPendingRequest(requestId, org, app.info(redirect), redirect, CHALLENGE, McpScopes.FULL, null,
        null, ling, 'local', Instant.now(), Instant.now().plusSeconds(600))
    when:
      def pages = [authorize(client_id: app.clientId, redirect_uri: redirect),
                   flow.consentPage('', waiting, ling, null)]*.entity*.toString()
    then:
      pages.every { !it.contains('on this computer') }
      pages.every { it.contains("the app that opens ${link} links") && it.contains('pass access on to a website') }
    where:
      redirect                                      || link
      'x-safari-https://chago.example/cb'           || 'x-safari-https://chago.example'
      'googlechromes://chago.example/cb'            || 'googlechromes://chago.example'
      'fwend-browser://localhost/open?u=chago'      || 'fwend-browser://localhost'
      'cursor://anysphere.cursor-mcp/oauth/cb'      || 'cursor://anysphere.cursor-mcp'
      'vscode:/callback'                            || 'vscode:'
  }

  def "allowing local assistants doesn't let an https assistant that isn't on the allowlist connect"() {
    given:
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['chatgpt.com'] as Set, true)
    expect:
      authorize().status == 403
  }

  def "with the allowlist, a metadata document is only fetched for a local assistant or app link that is allowed"() {
    given:
      sessions.policy(org) >> policy(McpAccessMode.EVERYONE, McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set, allowLocal,
        trusted as Set)
      def fetched = 0
      documents.enabled = true
      documents.resolver = { String host -> fetched++; [InetAddress.getByName('93.184.216.34')] } as McpHostResolver
      documents.transport = { URI url, InetAddress address, int max, Duration timeout ->
        fetched++; throw new McpClientUnavailable('kwong pastry is closed')
      } as McpMetadataTransport
    when:
      def response = authorize(client_id: 'https://always-wonder.example/client.json', redirect_uri: redirect)
    then:
      response.status == status
      (fetched > 0) == fetchedAny
    where:
      allowLocal | trusted    | redirect                                 || status | fetchedAny
      false      | []         | 'http://127.0.0.1:33418/callback'        || 403    | false
      true       | []         | 'http://127.0.0.1:33418/callback'        || 503    | true
      true       | []         | 'https://always-wonder.example/back'     || 403    | false
      true       | []         | 'https://93.184.216.34/back'             || 403    | false
      true       | []         | 'x:'                                     || 403    | false
      true       | []         | 'javascript:alert(1)'                    || 403    | false
      // an app's link: only fetched for when its scheme is trusted
      true       | []         | 'x-safari-https://chago.example/cb'      || 403    | false
      true       | ['cursor'] | 'googlechromes://chago.example/cb'       || 403    | false
      true       | []         | 'cursor://anysphere.cursor-mcp/oauth/cb' || 403    | false
      false      | ['cursor'] | 'cursor://anysphere.cursor-mcp/oauth/cb' || 503    | true
  }

  def "a password sign-in only counts from the browser that started the request"() {
    given:
      api.pending(requestId) >> pendingRequest()
    when:
      // another request's cookie, under this request's cookie name
      def cookies = otherBrowser ? bound(UUID.randomUUID()).collectEntries { k, v ->
        [k.replace(k[-8..-1], requestId.toString().take(8)), v] } : [:]
      def response = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(cookies))
    then:
      0 * authenticationApi.loginWithFingerprint(*_)
      response.status == 400
    where:
      otherBrowser << [false, true]
  }

  /** what a proxy that ends TLS sends on: http, saying the browser used https */
  UriInfo behindProxy() {
    def info = Stub(UriInfo)
    info.baseUri >> new URI('http://flags.kwong.example/')
    return info
  }

  def "over https only the __Host- cookie counts, behind a proxy that ends TLS too; over http the plain one does"() {
    given:
      api.pending(requestId) >> pendingRequest(ling)
      api.decline(requestId, ling, 'consent') >> true
      def cookie = flow.bindCookie(requestId, hostCookie)
      def headers = browser([(cookie.name): cookie.value], proto ? ['X-Forwarded-Proto': proto] : [:])
    when:
      def response = resource.consent(requestId.toString(), 'consent', 'full', 'deny',
        proxied ? behindProxy() : uri(), headers)
    then:
      (response.status == 303) == accepted
    where:
      proxied | proto   | hostCookie || accepted
      false   | null    | true       || true
      false   | null    | false      || false
      true    | 'https' | true       || true
      true    | 'https' | false      || false
      true    | null    | false      || true
      true    | null    | true       || false
  }

  def "the cookie a request is given behind a proxy that ends TLS is the one that finishes signing in for it"() {
    given:
      sessions.policy(org) >> policy()
      def forwarded = ['X-Forwarded-Proto': 'https', 'X-Forwarded-Host': 'flags.kwong.example']
      def page = resource.authorize('code', client.clientId, CALLBACK, CHALLENGE, 'S256', 'mcp:read', null, null,
        behindProxy(), browser([:], forwarded))
      def cookie = page.cookies.values().first()
    when:
      def response = resource.login(ticketIn(page), 'ling@kwong.example', 'tofu', behindProxy(),
        browser([(cookie.name): cookie.value], forwarded))
    then: "the password was checked, so the browser was recognised"
      1 * authenticationApi.loginWithFingerprint('ling@kwong.example', 'tofu') >> null
      cookie.name.startsWith('__Host-')
      response.entity.toString().contains("didn&#39;t match")
  }

  def "an SSO login over https doesn't take the plain cookie either, when it starts or when it comes back"() {
    given:
      api.pending(requestId) >> pendingRequest()
      api.pendingForLogin('nonce-orm', null) >> pendingRequest()
      def plain = flow.bindCookie(requestId, false)
      def headers = browser([(plain.name): plain.value], ['X-Forwarded-Proto': 'https'])
      def base = new URI('http://flags.kwong.example/')
    when:
      def started = continuation.starting(requestId.toString(), 'oauth:nonce-orm', headers, base)
      def back = continuation.completed('oauth:nonce-orm',
        new VerifiedSsoLogin('ling@kwong.example', 'Ling', 'oauth2-google', false, null, base), headers)
    then:
      0 * api.loginStarted(*_)
      0 * adapter.personFor(*_)
      !started
      back.status == 403
  }

  def "a wrong password shows the sign-in again; a right one shows what is being approved"() {
    given:
      api.pending(requestId) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> McpScopes.FULL
    when:
      def wrong = resource.login(ticket(), 'ling@kwong.example', 'juad', uri(), browser(bound()))
    then:
      1 * authenticationApi.loginWithFingerprint('ling@kwong.example', 'juad') >> null
      wrong.entity.toString().contains("didn&#39;t match")
    when:
      def right = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      1 * authenticationApi.loginWithFingerprint('ling@kwong.example', 'tofu') >> new PasswordLogin(new Person().id(new PersonId().id(ling)), 'fingerprint')
      1 * api.authenticated(requestId, ling, 'local', _) >> true
      1 * api.newConsentToken(requestId) >> 'consent-omu'
      right.status == 200
      right.entity.toString().contains('Lingling Kwong')
      right.entity.toString().contains('consent-omu')
      right.entity.toString().contains('value="full" checked')
    and: "it doesn't promise what the tools don't do: a feature marked secret is read like any other"
      !right.entity.toString().contains('never secret')
      right.entity.toString().contains('including those marked secret')
  }

  def "an assistant that only asked to read isn't offered changes, as it would only be given reading"() {
    given:
      api.pending(requestId) >> pendingRequest(null, McpScopes.READ)
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> McpScopes.FULL
      authenticationApi.loginWithFingerprint(*_) >> new PasswordLogin(new Person().id(new PersonId().id(ling)), 'fingerprint')
      api.authenticated(*_) >> true
      api.newConsentToken(_) >> 'consent-uni'
    when:
      def page = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      !page.entity.toString().contains('value="full"')
      page.entity.toString().contains('value="read" checked')
      page.entity.toString().contains('only asked to read')
  }

  def "someone who may only read is only offered reading"() {
    given:
      api.pending(requestId) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> McpScopes.READ
      authenticationApi.loginWithFingerprint(*_) >> new PasswordLogin(new Person().id(new PersonId().id(ling)), 'fingerprint')
      api.authenticated(*_) >> true
      api.newConsentToken(_) >> 'consent-uni'
    when:
      def page = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      !page.entity.toString().contains('value="full"')
      page.entity.toString().contains('value="read" checked')
  }

  def "someone their organisation won't let connect is sent back refused, before any approval"() {
    given:
      api.pending(requestId) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> null
      authenticationApi.loginWithFingerprint(*_) >> new PasswordLogin(new Person().id(new PersonId().id(ling)), 'fingerprint')
      api.authenticated(*_) >> true
    when:
      def response = resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      0 * api.newConsentToken(_)
      1 * api.finish(requestId)
      query(response).error == 'access_denied'
      query(response).iss == "$BASE/mcp/oauth"
  }

  def "someone refused after an SSO sign-in is sent back with the issuer, as after a password one"() {
    given:
      api.pendingForLogin('nonce-orm', null) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(*_) >> null
      adapter.personFor(*_) >> new Person().id(new PersonId().id(ling))
      api.authenticated(*_) >> true
    when:
      def response = continuation.completed('oauth:nonce-orm',
        new VerifiedSsoLogin('ling@kwong.example', 'Ling', 'oauth2-google', false, null, new URI("$BASE/")),
        browser(bound()))
    then:
      query(response).error == 'access_denied'
      query(response).iss == "$BASE/mcp/oauth"
  }

  def "with password sign-in turned off, only SSO is offered"() {
    given:
      flow.passwordLoginDisabled = true
    expect:
      resource.login(ticket(), 'ling@kwong.example', 'tofu', uri(), browser(bound())).status == 403
  }

  def "approval sends the code back with the state and issuer, at no more than was asked for or is allowed"() {
    given:
      api.pending(requestId) >> pendingRequest(ling, asked)
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> ceiling
    when:
      def response = resource.consent(requestId.toString(), 'consent-ling', chosen, 'approve', uri(),
        browser(bound(), ['Sec-Fetch-Site': 'same-origin']))
    then:
      1 * api.approve(requestId, ling, 'consent-ling', granted) >> 'code-kwong'
      response.status == 303
      query(response) == [code: 'code-kwong', state: 'char-siu', iss: "$BASE/mcp/oauth".toString()]
      response.cookies.values().every { it.maxAge == 0 }
    where:
      asked           | ceiling         | chosen  || granted
      McpScopes.FULL  | McpScopes.FULL  | 'full'  || McpScopes.FULL
      McpScopes.FULL  | McpScopes.FULL  | 'read'  || McpScopes.READ
      McpScopes.READ  | McpScopes.FULL  | 'full'  || McpScopes.READ
      McpScopes.FULL  | McpScopes.READ  | 'full'  || McpScopes.READ
      McpScopes.FULL  | McpScopes.FULL  | null    || McpScopes.READ
  }

  def "an approval from another site, another browser, or with an old page is refused"() {
    given:
      api.pending(requestId) >> pendingRequest(ling)
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(*_) >> McpScopes.FULL
      api.approve(requestId, ling, 'stale', _) >> null
      // only what is being tested stops the approval
      api.approve(requestId, ling, 'consent', _) >> 'code-would-be-issued'
    when:
      def response = resource.consent(requestId.toString(), token, 'full', 'approve', uri(),
        browser(hasCookie ? bound() : [:], headers))
    then:
      response.status in [400, 403]
      response.location == null
    where:
      token         | hasCookie | headers
      'consent'     | true      | ['Sec-Fetch-Site': 'cross-site']
      'consent'     | true      | ['Sec-Fetch-Site': 'same-site']
      'consent'     | false     | [:]
      'stale'       | true      | [:]
  }

  def "approval is checked again when given: taken out of the group meanwhile means refused"() {
    given:
      api.pending(requestId) >> pendingRequest(ling)
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(*_) >> null
    when:
      def response = resource.consent(requestId.toString(), 'consent', 'full', 'approve', uri(), browser(bound()))
    then:
      0 * api.approve(*_)
      1 * api.decline(requestId, ling, 'consent') >> true
      query(response).error == 'access_denied'
  }

  def "declining sends the client access_denied"() {
    given:
      api.pending(requestId) >> pendingRequest(ling)
    when:
      def response = resource.consent(requestId.toString(), 'consent', 'full', 'deny', uri(), browser(bound()))
    then:
      0 * api.approve(*_)
      1 * api.decline(requestId, ling, 'consent') >> true
      query(response).error == 'access_denied'
  }

  def "without the consent page's own token nothing is declined, and nothing goes back to the client"() {
    given: "someone who may not connect, so an approval would be a refusal too"
      api.pending(requestId) >> pendingRequest(ling)
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(*_) >> null
      api.decline(requestId, ling, 'stale') >> false
    when:
      def response = resource.consent(requestId.toString(), token, 'full', decision, uri(), browser(bound()))
    then:
      0 * api.finish(_)
      response.status == 400
      response.location == null
    where:
      token   | decision
      null    | 'deny'
      'stale' | 'deny'
      'stale' | null
      null    | 'approve'
      'stale' | 'approve'
  }

  McpCodeGrant grant(String scope = McpScopes.FULL) {
    new McpCodeGrant(ling, org, client.info(CALLBACK), CALLBACK, CHALLENGE, "$BASE/mcp", scope, 'local', Instant.now())
  }

  Map tokenJson(Response response) { CacheJsonMapper.mapper.readValue(response.entity.toString(), Map) }

  Response exchange(Map overrides = [:]) {
    def p = [grant_type: 'authorization_code', code: 'code-kwong', redirect_uri: CALLBACK, client_id: client.clientId,
             code_verifier: VERIFIER, resource: "$BASE/mcp"] + overrides
    resource.token(p.grant_type, p.code, p.redirect_uri, p.client_id, p.code_verifier, null, p.resource, uri(), browser())
  }

  def "a code with its verifier gets tokens for a new session"() {
    when:
      def response = exchange()
    then:
      1 * api.redeem('code-kwong') >> new McpCodeRedemption.Redeemed(grant())
      1 * sessions.create({ it.personId == ling && it.scope == McpScopes.FULL && it.client.clientIdentifier == 'claude.ai' }) >>
        new IssuedMcpTokens(UUID.randomUUID(), 'fhm_access', 'fhmr_refresh', Instant.now().plusSeconds(1800), McpScopes.FULL)
      1 * api.codeGotSession('code-kwong', _) >> true
      response.status == 200
      response.headers.getFirst('Cache-Control') == 'no-store'
      tokenJson(response).with {
        access_token == 'fhm_access' && refresh_token == 'fhmr_refresh' && token_type == 'Bearer' &&
          scope == 'mcp:read mcp:full' && expires_in > 1700
      }
  }

  def "a code is no good with the wrong verifier, client, redirect or resource, and nothing is created"() {
    given:
      api.redeem(_) >> new McpCodeRedemption.Redeemed(grant())
    when:
      def response = exchange(overrides)
    then:
      0 * sessions.create(_)
      response.status == 400
      tokenJson(response).error == error
    where:
      overrides                                                   || error
      [code_verifier: VERIFIER.reverse()]                         || 'invalid_grant'
      [code_verifier: 'short']                                    || 'invalid_request'
      [code_verifier: null]                                       || 'invalid_request'
      [client_id: 'fhc_someone.else']                             || 'invalid_grant'
      [redirect_uri: 'http://localhost:9/cb']                     || 'invalid_grant'
      [resource: 'https://other.example/mcp']                     || 'invalid_target'
  }

  def "a request that gets the code's client, redirect, verifier or resource wrong leaves the code unused"() {
    given:
      api.peek('code-kwong') >> grant()
    when:
      def response = exchange(overrides)
    then:
      0 * api.redeem(_)
      response.status == 400
    where:
      overrides << [[code_verifier: VERIFIER.reverse()], [client_id: 'fhc_someone.else'],
                    [redirect_uri: 'http://localhost:9/cb'], [resource: 'https://other.example/mcp']]
  }

  def "a code used twice ends whatever session it got"() {
    given:
      def session = UUID.randomUUID()
    when:
      def response = exchange()
    then:
      1 * api.redeem('code-kwong') >> new McpCodeRedemption.Reused(session, ling)
      1 * sessions.revoke(session, ling, null)
      0 * sessions.create(_)
      tokenJson(response).error == 'invalid_grant'
  }

  def "a code used again while it was being exchanged ends the session the exchange got"() {
    given:
      def session = UUID.randomUUID()
      api.redeem('code-kwong') >> new McpCodeRedemption.Redeemed(grant())
      sessions.create(_) >> new IssuedMcpTokens(session, 'fhm_access', 'fhmr_refresh', Instant.now().plusSeconds(1800),
        McpScopes.FULL)
    when:
      def response = exchange()
    then:
      1 * api.codeGotSession('code-kwong', session) >> false
      1 * sessions.revoke(session, ling, null)
      tokenJson(response).error == 'invalid_grant'
  }

  def "someone who may no longer connect gets no session"() {
    given:
      api.redeem(_) >> new McpCodeRedemption.Redeemed(grant())
      sessions.create(_) >> { throw new McpSessionApi.NoAccessException("your organisation doesn't allow this assistant") }
    expect:
      tokenJson(exchange()).error == 'invalid_grant'
  }

  def "the database being unavailable is a 503 to retry, not a reason to log in again"() {
    given:
      api.redeem(_) >> { throw new PersistenceException('db away') }
    when:
      def response = exchange()
    then:
      response.status == 503
      response.headers.getFirst('Retry-After') == '5'
  }

  def "refreshing maps to new tokens, or to logging in again"() {
    when:
      def response = resource.token('refresh_token', null, null, client.clientId, null, 'fhmr_old', null, uri(), browser())
    then:
      1 * sessions.refresh('fhmr_old') >> result
      response.status == status
      tokenJson(response)[key] == value
    where:
      result                                                                                                  || status | key            | value
      new McpRefreshResult.Refreshed(new IssuedMcpTokens(UUID.randomUUID(), 'fhm_new', 'fhmr_new', Instant.now().plusSeconds(60), 'read')) || 200 | 'access_token' | 'fhm_new'
      new McpRefreshResult.Ended(McpEndReason.REVOKED)                                                         || 400    | 'error'        | 'invalid_grant'
      McpRefreshResult.AlreadyRefreshed.INSTANCE                                                              || 400    | 'error'        | 'invalid_grant'
  }

  def "a refresh that doesn't say which client it is for is refused, and not rotated"() {
    when: "a public client must send its client_id (OAuth 2.1 4.3.1), so the token is bound to it"
      def response = resource.token('refresh_token', null, null, clientId, null, 'fhmr_kwong', null, uri(), browser())
    then:
      0 * sessions.refresh(_)
      response.status == 400
      tokenJson(response).error == 'invalid_request'
    where:
      clientId << [null, '']
  }

  def "a refresh token is refused for a client it wasn't issued to, and not rotated"() {
    given:
      sessions.refreshClient('fhmr_old') >> client.clientId
    when:
      def response = resource.token('refresh_token', null, null, 'fhc_another.client', null, 'fhmr_old', null, uri(), browser())
    then:
      0 * sessions.refresh(_)
      response.status == 400
      tokenJson(response).error == 'invalid_grant'
  }

  def "an unknown grant type is refused"() {
    expect:
      tokenJson(resource.token('password', null, null, null, null, null, null, uri(), browser())).error == 'unsupported_grant_type'
  }

  Response register(Object body) {
    resource.register(new ByteArrayInputStream(body instanceof String ? body.bytes :
      CacheJsonMapper.mapper.writeValueAsBytes(body)))
  }

  def "a client registers and gets an id this server recognises"() {
    when:
      def response = register([client_name: 'Cursor', redirect_uris: ['cursor://anysphere.cursor-mcp/oauth/callback'],
                                token_endpoint_auth_method: 'none', grant_types: ['authorization_code', 'refresh_token']])
      def json = tokenJson(response)
    then:
      response.status == 201
      json.token_endpoint_auth_method == 'none'
      registrations.registered(json.client_id as String).name == 'Cursor'
  }

  def "a registration that can't be supported is refused"() {
    expect:
      tokenJson(register(body)).error == error
    where:
      body                                                                                     || error
      [redirect_uris: ['https://claude.ai/cb'], token_endpoint_auth_method: 'client_secret_basic'] || 'invalid_client_metadata'
      [redirect_uris: ['https://claude.ai/cb'], grant_types: ['client_credentials']]            || 'invalid_client_metadata'
      [redirect_uris: ['https://claude.ai/cb'], response_types: ['token']]                      || 'invalid_client_metadata'
      [redirect_uris: ['http://chago.example/cb']]                                              || 'invalid_redirect_uri'
      [redirect_uris: ['kwongpastry:callback']]                                                 || 'invalid_redirect_uri'
      [client_name: 'Claude']                                                                   || 'invalid_redirect_uri'
      'not json'                                                                                || 'invalid_client_metadata'
      [client_name: 'x' * 20000, redirect_uris: ['https://claude.ai/cb']]                       || 'invalid_client_metadata'
  }

  // the login continuation: SSO logins started from the sign-in page come back to the request

  def "an SSO login may only start for a waiting request, from the browser that started it"() {
    given:
      api.pending(requestId) >> (state == 'waiting' ? pendingRequest() : state == 'signed-in' ? pendingRequest(UUID.randomUUID()) : null)
      api.loginStarted(requestId, 'nonce-fiona', null) >> true
    expect:
      continuation.starting(requestId.toString(), 'oauth:nonce-fiona', browser(hasCookie ? bound() : [:])) == ok
    where:
      state       | hasCookie || ok
      'waiting'   | true      || true
      'waiting'   | false     || false
      'gone'      | true      || false
      'signed-in' | true      || false
  }

  def "a SAML login records the request id it is waiting on"() {
    given:
      api.pending(requestId) >> pendingRequest()
    when:
      continuation.starting(requestId.toString(), 'saml:ONELOGIN_kwong', browser(bound()))
    then:
      1 * api.loginStarted(requestId, null, 'ONELOGIN_kwong') >> true
  }

  def "a login nothing waits on is an ordinary one"() {
    given:
      api.pendingForLogin('nonce-tofu', null) >> null
    expect:
      continuation.completed('oauth:nonce-tofu', new VerifiedSsoLogin('ling@kwong.example', 'Ling', 'oauth2-google', false, null),
        browser()) == null
  }

  def "a login started for a request that has since expired says so, rather than signing in to FeatureHub"() {
    given: "the request it was started for is no longer waiting, but was waiting on this login"
      api.pendingForLogin('nonce-chago', null) >> null
      api.waitedOnLogin('nonce-chago', null) >> true
    when:
      def response = continuation.completed('oauth:nonce-chago',
        new VerifiedSsoLogin('ling@kwong.example', 'Ling', 'oauth2-google', false, Instant.now()), browser(bound()))
    then:
      0 * adapter.personFor(*_)
      0 * api.authenticated(*_)
      response.status == 403
      response.entity.toString().contains('expired')
  }

  def "a login that comes back to another browser, or isn't fresh, never signs in or approves anything"() {
    given:
      api.pendingForLogin(null, 'ONELOGIN_orm') >> pendingRequest()
    when:
      def response = continuation.completed('saml:ONELOGIN_orm',
        new VerifiedSsoLogin('ling@kwong.example', 'Ling', 'kwong-saml', false, at), browser(hasCookie ? bound() : [:]))
    then:
      0 * adapter.personFor(*_)
      0 * api.authenticated(*_)
      response.status == 403
    where:
      hasCookie | at
      false     | Instant.now()
      true      | Instant.now().minus(Duration.ofMinutes(30))
  }

  def "a fresh login from the right browser goes on to approval, with forms relative to the callback"() {
    given:
      api.pendingForLogin('nonce-ling', null) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(*_) >> McpScopes.FULL
      api.newConsentToken(requestId) >> 'consent-isaan'
    when:
      def response = continuation.completed('oauth:nonce-ling',
        new VerifiedSsoLogin('ling@kwong.example', 'Ling', 'oauth2-google', false, null), browser(bound()))
    then:
      1 * adapter.personFor('ling@kwong.example', 'Ling', false) >> new Person().id(new PersonId().id(ling))
      1 * api.authenticated(requestId, ling, 'oauth2-google', _) >> true
      response.status == 200
      response.entity.toString().contains('action="../mcp/oauth/consent"')
  }

  def "someone who may not sign in at all is told so"() {
    given:
      api.pendingForLogin('nonce-juad', null) >> pendingRequest()
      adapter.personFor(*_) >> null
    expect:
      continuation.completed('oauth:nonce-juad', new VerifiedSsoLogin('juad@kwong.example', 'Juad', 'oauth2-google', true, null),
        browser(bound())).status == 403
  }
}
