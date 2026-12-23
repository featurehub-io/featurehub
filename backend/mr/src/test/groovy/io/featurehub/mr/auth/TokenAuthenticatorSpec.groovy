package io.featurehub.mr.auth

import io.featurehub.db.api.ActiveScimToken
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.mr.scim.ScimResource
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.api.ApplicationRolloutStrategyServiceDelegator
import io.featurehub.mr.api.AuthServiceDelegator
import io.featurehub.mr.api.ServiceAccountServiceDelegator
import io.featurehub.mr.api.ApplicationServiceDelegator
import io.featurehub.mr.api.GroupServiceDelegator
import io.featurehub.mr.api.FeatureServiceDelegator
import io.featurehub.mr.api.EnvironmentFeatureServiceDelegator
import io.featurehub.mr.api.PersonalAccessTokenServiceDelegator
import io.featurehub.mr.api.UserStateServiceDelegator
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.db.api.tokens.TokenScopes
import jakarta.ws.rs.core.Response
import cd.connect.app.config.ThreadLocalConfigurationSource
import spock.lang.Specification
import spock.lang.Unroll

import java.lang.reflect.Method
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class TokenAuthenticatorSpec extends Specification {
  AuthenticationRepository repository
  PersonalAccessTokenApi patApi
  ScimTokenApi scimApi
  TokenAuthenticator authenticator
  String pat
  UUID orgId

  static Method op(Class<?> clazz, String name) {
    return clazz.methods.find { it.name == name }
  }

  // a GET, a GET-like POST marked @ReadScope, an ordinary write, and a @SessionOnly operation
  static Method listTokens = op(PersonalAccessTokenServiceDelegator, 'listOwnAccessTokens')
  static Method validate = op(ApplicationRolloutStrategyServiceDelegator, 'validate')
  static Method saveHidden = op(UserStateServiceDelegator, 'saveHiddenEnvironments')
  static Method createToken = op(PersonalAccessTokenServiceDelegator, 'createOwnAccessToken')
  static Method logout = op(AuthServiceDelegator, 'logout')
  static Method replaceTempPassword = op(AuthServiceDelegator, 'replaceTempPassword')

  def setup() {
    repository = Mock()
    patApi = Mock()
    scimApi = Mock()
    authenticator = new TokenAuthenticator(repository, patApi, scimApi)
    patApi.allowedScopes(_) >> TokenScopes.INSTANCE.known
    pat = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
    orgId = UUID.randomUUID()
  }

  Person person(boolean mustReset = false) {
    return new Person().id(new PersonId().id(UUID.randomUUID())).email('lingling@kwongpastry.example')
      .passwordRequiresReset(mustReset)
  }

  SessionToken session(boolean mustReset = false) {
    return new SessionToken.Builder().person(person(mustReset)).sessionToken('ormkorn-session').build()
  }

  static final Set<String> READ_ONLY = ['read'] as Set
  static final Set<String> FULL_ACCESS = ['read', 'full'] as Set

  SessionToken patSession(Set<String> scopes, boolean inGroup = true, boolean mustReset = false) {
    return new SessionToken.Builder()
      .person(person(mustReset))
      .sessionToken(pat)
      .kind(AccessTokenKind.PERSONAL)
      .scopes(scopes)
      .tokenId(UUID.randomUUID())
      .organisationId(orgId)
      .ownerInAnyGroup(inGroup)
      .build()
  }

  int status(TokenDecision decision) {
    return decision instanceof TokenDecision.Accepted ? 200 : (decision as TokenDecision.Rejected).response.status
  }

  def "the operations used here carry the markers they should"() {
    expect:
      validate.isAnnotationPresent(io.featurehub.mr.api.ReadScope)
      createToken.isAnnotationPresent(io.featurehub.mr.api.SessionOnly)
      logout.isAnnotationPresent(io.featurehub.mr.api.SessionOnly)
      !saveHidden.isAnnotationPresent(io.featurehub.mr.api.ReadScope)
      !listTokens.isAnnotationPresent(io.featurehub.mr.api.SessionOnly)
  }

  def "no token is a 401"() {
    expect:
      status(authenticator.authenticate(token, listTokens, 'GET', null, true)) == 401
    where:
      token << [null, '', '   ']
  }

  @Unroll
  def "a session may call #name (#httpMethod)"() {
    given:
      repository.get('ormkorn-session') >> session()
    expect:
      status(authenticator.authenticate('ormkorn-session', method, httpMethod, null, true)) == 200
    where:
      name          | method      | httpMethod
      'a GET'       | listTokens  | 'GET'
      '@ReadScope'  | validate    | 'POST'
      'a write'     | saveHidden  | 'PUT'
      '@SessionOnly'| createToken | 'POST'
  }

  def "an unknown session is a 401"() {
    given:
      repository.get('ormkorn-session') >> null
    expect:
      status(authenticator.authenticate('ormkorn-session', listTokens, 'GET', null, true)) == 401
  }

  // an admin service account's token from before those were personal access tokens: 48 letters and digits
  static final String LEGACY = 'KwongPastryIsaanKhonKaen0123456789ormkornLingOrm'

  SessionToken legacySession(Set<String> scopes = FULL_ACCESS, boolean inGroup = true) {
    return new SessionToken.Builder()
      .person(person().personType(io.featurehub.mr.model.PersonType.SERVICEACCOUNT))
      .sessionToken(LEGACY)
      .kind(AccessTokenKind.PERSONAL)
      .scopes(scopes)
      .tokenId(UUID.randomUUID())
      .organisationId(orgId)
      .ownerInAnyGroup(inGroup)
      .build()
  }

  def "the legacy token used here is the length of one"() {
    expect:
      LEGACY.length() == TokenAuthenticator.LEGACY_TOKEN_LENGTH
  }

  @Unroll
  def "a legacy token that isn't a session is looked up as a token, and calling #name (#httpMethod) gets #expected"() {
    given:
      repository.get(LEGACY) >> null
      repository.getLegacyPersonalAccessToken(LEGACY, '198.51.100.7') >> legacySession()
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(LEGACY, method, httpMethod, '198.51.100.7', true)) == expected
    where:
      name           | method      | httpMethod || expected
      'a GET'        | listTokens  | 'GET'      || 200
      'a write'      | saveHidden  | 'PUT'      || 200
      '@SessionOnly' | createToken | 'POST'     || 403
  }

  def "a legacy token is refused while its owner is in no group"() {
    given:
      repository.get(LEGACY) >> null
      repository.getLegacyPersonalAccessToken(LEGACY, null) >> legacySession(FULL_ACCESS, false)
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(LEGACY, listTokens, 'GET', null, true)) == 403
  }

  def "a legacy token is refused while its organisation has tokens turned off"() {
    given:
      repository.get(LEGACY) >> null
      repository.getLegacyPersonalAccessToken(LEGACY, null) >> legacySession()
      patApi.isEnabled(orgId) >> false
    expect:
      status(authenticator.authenticate(LEGACY, listTokens, 'GET', null, true)) == 401
  }

  def "a legacy token held to a read only scope can't make changes"() {
    given:
      repository.get(LEGACY) >> null
      repository.getLegacyPersonalAccessToken(LEGACY, null) >> legacySession(READ_ONLY)
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(LEGACY, saveHidden, 'PUT', null, true)) == 403
  }

  def "an unknown legacy token is a 401"() {
    given:
      repository.get(LEGACY) >> null
      repository.getLegacyPersonalAccessToken(LEGACY, null) >> null
    expect:
      status(authenticator.authenticate(LEGACY, listTokens, 'GET', null, true)) == 401
  }

  @Unroll
  def "an unknown session that can't be a legacy token (#why) costs no second lookup"() {
    when:
      def decision = authenticator.authenticate(token, listTokens, 'GET', null, true)
    then:
      1 * repository.get(token) >> null
      0 * repository.getLegacyPersonalAccessToken(_, _)
      status(decision) == 401
    where:
      why                  | token
      'a session\'s length' | 'ormkorn-session'
      '36 characters'      | 'a' * 36
      '47 characters'      | LEGACY.substring(1)
      '49 characters'      | LEGACY + 'x'
      'not only letters and digits' | LEGACY.substring(1) + '-'
  }

  def "a session of a legacy token's length is still a session"() {
    given:
      repository.get(LEGACY) >> new SessionToken.Builder().person(person()).sessionToken(LEGACY).build()
    when:
      def decision = authenticator.authenticate(LEGACY, createToken, 'POST', null, true)
    then:
      0 * repository.getLegacyPersonalAccessToken(_, _)
      status(decision) == 200
  }

  def "a session whose password must be reset may only call what allows it"() {
    given:
      repository.get('ormkorn-session') >> session(true)
    expect:
      status(authenticator.authenticate('ormkorn-session', listTokens, 'GET', null, true)) == 401
      status(authenticator.authenticate('ormkorn-session', replaceTempPassword, 'PUT', null, true)) == 200
    and: "unless the caller doesn't enforce it"
      status(authenticator.authenticate('ormkorn-session', listTokens, 'GET', null, false)) == 200
  }

  @Unroll
  def "a #scope token calling #name (#httpMethod) gets #expected"() {
    given:
      repository.getPersonalAccessToken(pat, '198.51.100.7') >> patSession(scope)
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(pat, method, httpMethod, '198.51.100.7', true)) == expected
    where:
      scope                          | name           | method      | httpMethod || expected
      FULL_ACCESS  | 'a GET'        | listTokens  | 'GET'      || 200
      FULL_ACCESS  | '@ReadScope'   | validate    | 'POST'     || 200
      FULL_ACCESS  | 'a write'      | saveHidden  | 'PUT'      || 200
      FULL_ACCESS  | '@SessionOnly' | createToken | 'POST'     || 403
      FULL_ACCESS  | 'logout'       | logout      | 'GET'      || 403
      READ_ONLY  | 'a GET'        | listTokens  | 'GET'      || 200
      READ_ONLY  | '@ReadScope'   | validate    | 'POST'     || 200
      READ_ONLY  | 'a write'      | saveHidden  | 'PUT'      || 403
      READ_ONLY  | '@SessionOnly' | createToken | 'POST'     || 403
      READ_ONLY  | 'logout'       | logout      | 'GET'      || 403
  }

  def "a malformed token never reaches the repository"() {
    when:
      def decision = authenticator.authenticate('fhp_not-a-real-token_abcdef', listTokens, 'GET', null, true)
    then:
      status(decision) == 401
      0 * repository._
  }

  def "an unknown token is a 401"() {
    given:
      repository.getPersonalAccessToken(pat, null) >> null
    expect:
      status(authenticator.authenticate(pat, listTokens, 'GET', null, true)) == 401
  }

  def "a token is refused while the organisation has tokens turned off"() {
    given:
      repository.getPersonalAccessToken(pat, null) >> patSession(FULL_ACCESS)
      patApi.isEnabled(orgId) >> false
    when:
      def decision = authenticator.authenticate(pat, listTokens, 'GET', null, true)
    then:
      status(decision) == 401
      (decision as TokenDecision.Rejected).response.entity.toString().contains('turned off')
  }

  def "a token can't get round a forced password reset, even where a session could"() {
    given:
      repository.getPersonalAccessToken(pat, null) >> patSession(FULL_ACCESS, true, true)
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(pat, replaceTempPassword, 'PUT', null, true)) == 401
      status(authenticator.authenticate(pat, listTokens, 'GET', null, false)) == 401
  }

  def "the token of someone in no group is a 403"() {
    given:
      repository.getPersonalAccessToken(pat, null) >> patSession(FULL_ACCESS, false)
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(pat, listTokens, 'GET', null, true)) == 403
  }

  @Unroll
  def "a #kind token is not accepted on the admin API"() {
    expect:
      status(authenticator.authenticate(AccessTokenFormat.INSTANCE.generate(kind), listTokens, 'GET', null, true)) == 401
    where:
      kind << [AccessTokenKind.MCP, AccessTokenKind.MCP_REFRESH, AccessTokenKind.SCIM]
  }

  def "an accepted token carries its kind, scope and id"() {
    given:
      def token = patSession(READ_ONLY)
      repository.getPersonalAccessToken(pat, null) >> token
      patApi.isEnabled(orgId) >> true
    when:
      def decision = authenticator.authenticate(pat, listTokens, 'GET', null, true) as TokenDecision.Accepted
    then:
      decision.token.kind == AccessTokenKind.PERSONAL
      decision.token.scopes == READ_ONLY
      decision.token.tokenId == token.tokenId
      !decision.token.isSession()
  }

  // one operation from each row of the scope table, with the scopes the table says it needs
  static Map<String, List> scopedOps = [
    'feature-values'               : [op(EnvironmentFeatureServiceDelegator, 'updateFeatureForEnvironment'), 'PUT', ['feature-values']],
    'features'                     : [op(FeatureServiceDelegator, 'createFeaturesForApplication'), 'POST', ['features']],
    'group-management'             : [op(GroupServiceDelegator, 'createGroup'), 'POST', ['group-management']],
    'group-members'                : [op(GroupServiceDelegator, 'addPersonToGroup'), 'POST', ['group-members']],
    'group-management and members' : [op(GroupServiceDelegator, 'updateGroupOnPortfolio'), 'PUT', ['group-management', 'group-members']],
    'portfolios-applications'      : [op(ApplicationServiceDelegator, 'createApplication'), 'POST', ['portfolios-applications']],
    'full only'                    : [op(ServiceAccountServiceDelegator, 'resetApiKey'), 'POST', ['full']],
  ]

  static Map<String, Set<String>> tokens = [
    'read only'              : ['read'] as Set,
    'features preset'        : ['read', 'features', 'feature-values'] as Set,
    'feature-values'         : ['read', 'feature-values'] as Set,
    'features'               : ['read', 'features'] as Set,
    'group-management'       : ['read', 'group-management'] as Set,
    'group-members'          : ['read', 'group-members'] as Set,
    'both group scopes'      : ['read', 'group-management', 'group-members'] as Set,
    'portfolios-applications': ['read', 'portfolios-applications'] as Set,
    'full'                   : ['read', 'full'] as Set,
  ]

  @Unroll
  def "a #tokenName token calling the #opName operation is #outcome"() {
    given:
      def (Method method, String httpMethod, List<String> needs) = scopedOps[opName]
      def held = tokens[tokenName]
      repository.getPersonalAccessToken(pat, null) >> patSession(held)
      patApi.isEnabled(orgId) >> true
    when:
      def decision = authenticator.authenticate(pat, method, httpMethod, null, true)
    then:
      def allowed = held.contains('full') || held.containsAll(needs)
      status(decision) == (allowed ? 200 : 403)
      allowed || needs.findAll { !held.contains(it) }.every {
        (decision as TokenDecision.Rejected).response.entity.toString().contains("`${it}`")
      }
    where:
      [tokenName, opName] << [tokens.keySet().toList(), scopedOps.keySet().toList()].combinations()
      outcome = (tokens[tokenName].contains('full') || tokens[tokenName].containsAll(scopedOps[opName][2])) ? 'allowed' : 'refused'
  }

  def "a token holding a scope the organisation no longer allows is suspended, and works again once it is allowed"() {
    given:
      def allowed = ['read', 'features', 'feature-values'] as Set
      PersonalAccessTokenApi policy = Stub() {
        isEnabled(orgId) >> true
        allowedScopes(orgId) >> { allowed }
      }
      def authenticator = new TokenAuthenticator(repository, policy, scimApi)
      repository.getPersonalAccessToken(pat, null) >> patSession(FULL_ACCESS)
    when:
      def suspended = authenticator.authenticate(pat, listTokens, 'GET', null, true)
      allowed = TokenScopes.INSTANCE.known
      def again = authenticator.authenticate(pat, listTokens, 'GET', null, true)
    then:
      status(suspended) == 401
      (suspended as TokenDecision.Rejected).response.entity.toString().contains("doesn't allow: full")
      again instanceof TokenDecision.Accepted
  }

  def "a token holding a scope this version doesn't know isn't suspended by it, and can't use it"() {
    given: "findActive drops unknown names, so the token arrives with only the ones known here"
      repository.getPersonalAccessToken(pat, null) >> patSession(['read', 'features'] as Set)
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(pat, scopedOps['features'][0], 'POST', null, true)) == 200
      status(authenticator.authenticate(pat, scopedOps['full only'][0], 'POST', null, true)) == 403
  }
  // the switch comes before every 403: whatever the token's scope, its owner's groups and the operation, a token
  // in an organisation that has them off gets the 401 that says so
  @Unroll
  def "with tokens turned off, a #scope token of an owner #groups calling #name gets 401"() {
    given:
      repository.getPersonalAccessToken(pat, null) >> patSession(scope, inGroup)
      patApi.isEnabled(orgId) >> false
    when:
      def decision = authenticator.authenticate(pat, op, httpMethod, null, true)
    then:
      status(decision) == 401
      (decision as TokenDecision.Rejected).response.entity.toString().contains('turned off')
    where:
      [scope, inGroup, op, httpMethod] << [
        [READ_ONLY, FULL_ACCESS],
        [true, false],
        [[listTokens, 'GET'], [saveHidden, 'PUT'], [logout, 'GET']]
      ].combinations().collect { s, g, o -> [s, g, o[0], o[1]] }
      groups = inGroup ? 'in a group' : 'in no group'
      name = op.name
  }

  def "when the endpoint knows its organisation, a token there while they are turned off is never looked up"() {
    when:
      def decision = authenticator.authenticate(pat, listTokens, 'GET', null, true, orgId, null)
    then:
      1 * patApi.isEnabled(orgId) >> false
      0 * repository.getPersonalAccessToken(_, _)
      status(decision) == 401
      (decision as TokenDecision.Rejected).response.entity.toString().contains('turned off')
  }

  def "when the endpoint knows its organisation and tokens are on, the token is looked up and checked as usual"() {
    given:
      patApi.isEnabled(orgId) >> true
    when:
      def decision = authenticator.authenticate(pat, listTokens, 'GET', null, true, orgId, null)
    then:
      1 * repository.getPersonalAccessToken(pat, null) >> patSession(READ_ONLY)
      decision instanceof TokenDecision.Accepted
  }

  def "on an endpoint that knows its organisation, a token from another organisation is refused as unknown"() {
    given: "the token belongs to orgId, the endpoint to kornaphat's organisation"
      def otherOrg = UUID.randomUUID()
      patApi.isEnabled(_) >> true
      repository.getPersonalAccessToken(pat, null) >> patSession(FULL_ACCESS)
    expect:
      status(authenticator.authenticate(pat, listTokens, 'GET', null, true, otherOrg, null)) == 401
      status(authenticator.authenticate(pat, listTokens, 'GET', null, true, orgId, null)) == 200
  }

  @Unroll
  def "an endpoint's gate is asked first, for a #description, and nothing is looked up when it refuses"() {
    given:
      def asked = []
      EndpointGate gate = { k, org -> asked << [k, org]; Response.status(404).build() }
    when:
      def decision = authenticator.authenticate(token, listTokens, 'GET', null, true, orgId, gate)
    then:
      0 * repository._
      0 * patApi._
      status(decision) == 404
      asked == [[kind, orgId]]
    where:
      description           | token                                                        | kind
      'personal token'      | AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL) | AccessTokenKind.PERSONAL
      'session'             | 'ormkorn-session'                                            | null
      'request with none'   | null                                                         | null
  }

  def "a legacy token that isn't a session is asked of the gate again as a personal token, before it is looked up"() {
    given: "a gate that lets sessions through but not personal tokens"
      def asked = []
      EndpointGate gate = { k, org -> asked << k; k == AccessTokenKind.PERSONAL ? Response.status(404).build() : null }
      repository.get(LEGACY) >> null
    when:
      def decision = authenticator.authenticate(LEGACY, listTokens, 'GET', null, true, orgId, gate)
    then:
      0 * repository.getLegacyPersonalAccessToken(_, _)
      status(decision) == 404
      asked == [null, AccessTokenKind.PERSONAL]
  }

  def "a legacy token goes on as usual when the gate lets personal tokens through"() {
    given:
      EndpointGate gate = { k, org -> null }
      repository.get(LEGACY) >> null
      repository.getLegacyPersonalAccessToken(LEGACY, null) >> legacySession()
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(LEGACY, listTokens, 'GET', null, true, orgId, gate)) == 200
  }

  def "a request goes on as usual when the endpoint's gate lets it through"() {
    given:
      repository.get('ormkorn-session') >> session()
      EndpointGate gate = { k, org -> null }
    expect:
      authenticator.authenticate('ormkorn-session', listTokens, 'GET', null, true, orgId, gate) instanceof TokenDecision.Accepted
  }

  @Unroll
  def "when #what fails, the answer is 503 with Retry-After, never a 401 or 403"() {
    given:
      repository.get(_) >> { throw new jakarta.persistence.PersistenceException("connection refused") }
      repository.getPersonalAccessToken(_, _) >> { throw new jakarta.persistence.PersistenceException("connection refused") }
      patApi.isEnabled(_) >> { throw new jakarta.persistence.PersistenceException("pool exhausted") }
    when:
      def decision = authenticator.authenticate(token(), listTokens, 'GET', null, true)
      def response = (decision as TokenDecision.Rejected).response
    then:
      response.status == 503
      response.getHeaderString('Retry-After') == '5'
    where:
      what                                | token
      'looking up a session'              | { 'ormkorn-session' }
      'looking up a personal access token' | { AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL) }
  }

  @Unroll
  def "a bug (#problem) looking up a #what isn't a 503, as retrying wouldn't help"() {
    given:
      repository.get(_) >> { throw problem }
      repository.getPersonalAccessToken(_, _) >> { throw problem }
    when:
      authenticator.authenticate(token(), listTokens, 'GET', null, true)
    then:
      thrown(problem.class)
    where:
      what                    | token                                                              | problem
      'session'               | { 'ormkorn-session' }                                              | new NullPointerException('juad')
      'personal access token' | { AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL) } | new ClassCastException('tofu')
  }

  TokenAuthenticator configured(Map<String, String> config) {
    ThreadLocalConfigurationSource.createContext(config)
    try {
      return new TokenAuthenticator(repository, patApi, scimApi)
    } finally {
      ThreadLocalConfigurationSource.clearContext()
    }
  }

  def "an organisation the operator has blocked gets 403, without a lookup when the endpoint knows the organisation"() {
    given:
      def blocking = configured(['pat.blocked-organisations': "${UUID.randomUUID()}, ${orgId}, not-an-id".toString()])
      patApi.isEnabled(orgId) >> true
    when:
      def decision = blocking.authenticate(pat, listTokens, 'GET', null, true, orgId, null)
    then:
      0 * repository.getPersonalAccessToken(_, _)
      status(decision) == 403
      (decision as TokenDecision.Rejected).response.entity.toString().contains('blocked')
  }

  def "an organisation the operator has blocked gets 403 once its token is found, when the endpoint doesn't know it"() {
    given:
      def blocking = configured(['pat.blocked-organisations': orgId.toString()])
      repository.getPersonalAccessToken(pat, null) >> patSession(FULL_ACCESS)
      patApi.isEnabled(orgId) >> true
    expect:
      status(blocking.authenticate(pat, listTokens, 'GET', null, true)) == 403
  }

  def "a token over its rate limit gets 429 with Retry-After, before it is looked up"() {
    given:
      def limited = configured(['pat.rate-limit.per-token-per-minute': '2'])
      limited.perToken.clock = Clock.fixed(Instant.parse('2026-12-17T10:00:00Z'), ZoneOffset.UTC)
      patApi.isEnabled(orgId) >> true
    when:
      def first = limited.authenticate(pat, listTokens, 'GET', null, true)
      def second = limited.authenticate(pat, listTokens, 'GET', null, true)
      def third = limited.authenticate(pat, listTokens, 'GET', null, true)
      def otherToken = limited.authenticate(AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL), listTokens, 'GET', null, true)
    then:
      3 * repository.getPersonalAccessToken(_, null) >> patSession(READ_ONLY)
      first instanceof TokenDecision.Accepted
      second instanceof TokenDecision.Accepted
      status(third) == 429
      (third as TokenDecision.Rejected).response.getHeaderString('Retry-After') == '30'
      otherToken instanceof TokenDecision.Accepted
  }

  def "an organisation over its rate limit gets 429, whichever of its tokens is used"() {
    given:
      def limited = configured(['pat.rate-limit.per-organisation-per-minute': '1'])
      limited.perOrganisation.clock = Clock.fixed(Instant.parse('2026-12-17T10:00:00Z'), ZoneOffset.UTC)
      patApi.isEnabled(orgId) >> true
      repository.getPersonalAccessToken(_, null) >> patSession(READ_ONLY)
    expect:
      limited.authenticate(pat, listTokens, 'GET', null, true) instanceof TokenDecision.Accepted
      status(limited.authenticate(AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL), listTokens, 'GET', null, true)) == 429
  }

  def "made up tokens sent at an organisation's endpoint don't use up its limit"() {
    given:
      def limited = configured(['pat.rate-limit.per-organisation-per-minute': '2'])
      limited.perOrganisation.clock = Clock.fixed(Instant.parse('2026-12-17T10:00:00Z'), ZoneOffset.UTC)
      patApi.isEnabled(orgId) >> true
      repository.getPersonalAccessToken(pat, null) >> patSession(READ_ONLY)
      repository.getPersonalAccessToken({ it != pat }, null) >> null
    when: "someone sends well formed tokens nobody issued"
      def madeUp = (1..20).collect {
        status(limited.authenticate(AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL), listTokens, 'GET',
          null, true, orgId, null))
      }
    then: "they are unknown, and the organisation's real token still works"
      madeUp.every { it == 401 }
      limited.authenticate(pat, listTokens, 'GET', null, true, orgId, null) instanceof TokenDecision.Accepted
  }

  def "a request the token may not make, or that its own limit stops, isn't charged to the organisation"() {
    given:
      def limited = configured(['pat.rate-limit.per-organisation-per-minute': '1', 'pat.rate-limit.per-token-per-minute': '1'])
      def fixed = Clock.fixed(Instant.parse('2026-12-17T10:00:00Z'), ZoneOffset.UTC)
      limited.perOrganisation.clock = fixed
      limited.perToken.clock = fixed
      patApi.isEnabled(orgId) >> true
      def runaway = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
      def readOnly = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
      repository.getPersonalAccessToken(_, null) >> patSession(READ_ONLY)
    when: "a read only token tries a write, and is refused by its scope"
      def write = limited.authenticate(readOnly, saveHidden, 'PUT', null, true)
    and: "another token goes over its own limit"
      def runawayStatuses = (1..3).collect { status(limited.authenticate(runaway, createToken, 'POST', null, true)) }
    then: "neither used the organisation's one request"
      status(write) == 403
      runawayStatuses == [403, 429, 429]
      limited.authenticate(pat, listTokens, 'GET', null, true) instanceof TokenDecision.Accepted
      status(limited.authenticate(AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL), listTokens, 'GET', null, true)) == 429
  }

  def "sessions are never rate limited"() {
    given:
      def limited = configured(['pat.rate-limit.per-token-per-minute': '1', 'pat.rate-limit.per-organisation-per-minute': '1'])
      repository.get('ormkorn-session') >> session()
    expect:
      (1..5).every { limited.authenticate('ormkorn-session', listTokens, 'GET', null, true) instanceof TokenDecision.Accepted }
  }

  // ---- SCIM

  static Method findUsers = op(ScimResource, 'findUsers')
  static Method createUser = op(ScimResource, 'createUser')

  String scimToken = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.SCIM)

  ActiveScimToken activeScim() {
    return new ActiveScimToken(UUID.randomUUID(), 'okta', orgId, Instant.now().plusSeconds(3600))
  }

  def "while SCIM is off every SCIM call gets 404, and no token is looked up"() {
    given:
      scimApi.isEnabled() >> false
    when:
      def decision = authenticator.authenticate(token, findUsers, 'GET', null, true)
    then:
      status(decision) == 404
      (decision as TokenDecision.Rejected).response.mediaType.toString() == 'application/scim+json'
      0 * scimApi.findActive(_, _)
      0 * repository._
    where:
      token << [null, 'ormkorn-session', AccessTokenFormat.INSTANCE.generate(AccessTokenKind.SCIM)]
  }

  def "a SCIM endpoint takes only a SCIM token: #what gets 401 without anything being looked up"() {
    given:
      scimApi.isEnabled() >> true
    when:
      def decision = authenticator.authenticate(token, createUser, 'POST', null, true)
    then:
      status(decision) == 401
      (decision as TokenDecision.Rejected).response.entity.toString().contains('urn:ietf:params:scim:api:messages:2.0:Error')
      0 * scimApi.findActive(_, _)
      0 * repository._
      0 * patApi._
    where:
      what                          | token
      'no token'                    | null
      'a session'                   | 'ormkorn-session'
      'a personal access token'     | AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
      'a badly formed SCIM token'   | 'fhs_kwong'
  }

  def "an active SCIM token is accepted for the organisation, with no person"() {
    given:
      scimApi.isEnabled() >> true
      def active = activeScim()
      scimApi.findActive(scimToken, '203.0.113.9') >> active
    when:
      def decision = authenticator.authenticate(scimToken, createUser, 'POST', '203.0.113.9', true) as TokenDecision.Accepted
    then:
      decision.token.kind == AccessTokenKind.SCIM
      decision.token.tokenId == active.id
      decision.token.organisationId == orgId
      decision.token.person == null
      !decision.token.isSession()
  }

  def "a SCIM token only works at its own organisation's endpoint, as if it were unknown elsewhere"() {
    given:
      scimApi.isEnabled() >> true
      scimApi.findActive(scimToken, null) >> activeScim()
    expect:
      status(authenticator.authenticate(scimToken, findUsers, 'GET', null, true, UUID.randomUUID())) == 401
      authenticator.authenticate(scimToken, findUsers, 'GET', null, true, orgId) instanceof TokenDecision.Accepted
      authenticator.authenticate(scimToken, findUsers, 'GET', null, true) instanceof TokenDecision.Accepted
  }

  def "an unknown, revoked or expired SCIM token gets 401"() {
    given:
      scimApi.isEnabled() >> true
      scimApi.findActive(scimToken, null) >> null
    when:
      def decision = authenticator.authenticate(scimToken, findUsers, 'GET', null, true)
    then: "saying how to authenticate, as RFC 6750 asks"
      status(decision) == 401
      (decision as TokenDecision.Rejected).response.getHeaderString('WWW-Authenticate') == 'Bearer realm="scim"'
  }

  def "a SCIM token is refused by every other endpoint, without being looked up"() {
    when:
      def decision = authenticator.authenticate(scimToken, listTokens, 'GET', null, true)
    then:
      status(decision) == 401
      0 * scimApi.findActive(_, _)
      0 * repository._
  }

  def "a SCIM token past its rate limit gets 429 with Retry-After"() {
    given:
      def limited = configured(['scim.rate-limit.per-token-per-minute': '2'])
      scimApi.isEnabled() >> true
      scimApi.findActive(scimToken, null) >> activeScim()
    when:
      def answers = (1..3).collect { limited.authenticate(scimToken, findUsers, 'GET', null, true) }
    then:
      answers.take(2).every { it instanceof TokenDecision.Accepted }
      status(answers[2]) == 429
      (answers[2] as TokenDecision.Rejected).response.getHeaderString('Retry-After') != null
  }

  def "when the database fails a SCIM call gets 503 with Retry-After, never 401"() {
    given:
      scimApi.isEnabled() >> true
      scimApi.findActive(scimToken, null) >> { throw new jakarta.persistence.PersistenceException("connection refused") }
    when:
      def decision = authenticator.authenticate(scimToken, findUsers, 'GET', null, true)
    then:
      status(decision) == 503
      (decision as TokenDecision.Rejected).response.getHeaderString('Retry-After') != null
  }
}
