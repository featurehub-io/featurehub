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
  SsoPersonResolver adapter = Mock()
  McpClientRegistrations registrations
  McpClientMetadataDocuments documents
  McpAuthorisationFlow flow
  McpAuthorisationResource resource
  McpLoginContinuation continuation
  McpClient client
  UUID org = UUID.randomUUID()
  UUID ling = UUID.randomUUID()
  UUID requestId = UUID.randomUUID()

  static final String CALLBACK = 'https://claude.ai/api/mcp/auth_callback'
  static final String VERIFIER = 'kornaphat-sethratanapong-always-wonder-keep-silent-1234'
  static final String CHALLENGE = McpAuthorisationResource.s256(VERIFIER)
  static final String BASE = 'https://flags.kwong.example'

  static McpPolicy policy(McpAccessMode access = McpAccessMode.EVERYONE, McpClientPolicy clients = McpClientPolicy.ANY,
                          Set<String> allowed = [] as Set) {
    new McpPolicy(access, Duration.ofDays(1), Duration.ofMinutes(30), clients, allowed, McpProductionWrites.DENY)
  }

  def setup() {
    api.signingKeys() >> [new McpSigningKey('kwong', ('kwong' * 10).bytes)]
    registrations = new McpClientRegistrations(api)
    documents = new McpClientMetadataDocuments()
    documents.enabled = false
    flow = new McpAuthorisationFlow(api, sessions, registrations, providers, personApi, organizationApi)
    resource = new McpAuthorisationResource(flow, documents, sessions, authenticationApi)
    continuation = new McpLoginContinuation(flow, adapter)
    providers.providers >> []
    sessions.organisationHere() >> org
    client = registrations.register('Claude', [CALLBACK])
    personApi.get(ling, _) >> new Person().name('Lingling Kwong')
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

  def "a good request is kept, bound to this browser, and the person is asked to sign in"() {
    given:
      sessions.policy(org) >> policy()
    when:
      def response = authorize()
    then:
      1 * api.createPending({ NewMcpPendingRequest r ->
        r.scope == McpScopes.FULL && r.codeChallenge == CHALLENGE && r.client.clientIdentifier == 'claude.ai' &&
          r.state == 'char-siu' }) >> pendingRequest()
      response.status == 200
      response.entity.toString().contains('Claude')
      response.headers.getFirst('X-Frame-Options') == 'DENY'
      response.headers.getFirst('Content-Security-Policy').toString().contains("frame-ancestors 'none'")
    and: "the cookie can only come back to this server, over https, but does come back from a SAML IdP's POST"
      def cookie = response.cookies.values().first()
      cookie.name.startsWith('__Host-fh-mcp-')
      cookie.secure && cookie.httpOnly && cookie.path == '/'
      cookie.sameSite == NewCookie.SameSite.NONE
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
      1 * api.createPending(_) >> pendingRequest()
      response.status == 200
  }

  def "a password sign-in only counts from the browser that started the request"() {
    given:
      api.pending(requestId) >> pendingRequest()
    when:
      // another request's cookie, under this request's cookie name
      def cookies = otherBrowser ? bound(UUID.randomUUID()).collectEntries { k, v ->
        [k.replace(k[-8..-1], requestId.toString().take(8)), v] } : [:]
      def response = resource.login(requestId.toString(), 'ling@kwong.example', 'tofu', uri(), browser(cookies))
    then:
      0 * authenticationApi.login(*_)
      response.status == 400
    where:
      otherBrowser << [false, true]
  }

  def "a wrong password shows the sign-in again; a right one shows what is being approved"() {
    given:
      api.pending(requestId) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> McpScopes.FULL
    when:
      def wrong = resource.login(requestId.toString(), 'ling@kwong.example', 'juad', uri(), browser(bound()))
    then:
      1 * authenticationApi.login('ling@kwong.example', 'juad') >> null
      wrong.entity.toString().contains("didn&#39;t match")
    when:
      def right = resource.login(requestId.toString(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      1 * authenticationApi.login('ling@kwong.example', 'tofu') >> new Person().id(new PersonId().id(ling))
      1 * api.authenticated(requestId, ling, 'local', _) >> true
      1 * api.newConsentToken(requestId) >> 'consent-omu'
      right.status == 200
      right.entity.toString().contains('Lingling Kwong')
      right.entity.toString().contains('consent-omu')
      right.entity.toString().contains('value="full" checked')
  }

  def "someone who may only read is only offered reading"() {
    given:
      api.pending(requestId) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> McpScopes.READ
      authenticationApi.login(*_) >> new Person().id(new PersonId().id(ling))
      api.authenticated(*_) >> true
      api.newConsentToken(_) >> 'consent-uni'
    when:
      def page = resource.login(requestId.toString(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
    then:
      !page.entity.toString().contains('value="full"')
      page.entity.toString().contains('value="read" checked')
  }

  def "someone their organisation won't let connect is sent back refused, before any approval"() {
    given:
      api.pending(requestId) >> pendingRequest()
      sessions.policy(org) >> policy()
      sessions.scopeCeiling(ling, org, _) >> null
      authenticationApi.login(*_) >> new Person().id(new PersonId().id(ling))
      api.authenticated(*_) >> true
    when:
      def response = resource.login(requestId.toString(), 'ling@kwong.example', 'tofu', uri(), browser(bound()))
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
      resource.login(requestId.toString(), 'ling@kwong.example', 'tofu', uri(), browser(bound())).status == 403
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
      query(response).error == 'access_denied'
  }

  def "declining sends the client access_denied"() {
    given:
      api.pending(requestId) >> pendingRequest(ling)
    when:
      def response = resource.consent(requestId.toString(), 'consent', 'full', 'deny', uri(), browser(bound()))
    then:
      0 * api.approve(*_)
      1 * api.finish(requestId)
      query(response).error == 'access_denied'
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
