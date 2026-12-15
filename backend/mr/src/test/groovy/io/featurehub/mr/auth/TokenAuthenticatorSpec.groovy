package io.featurehub.mr.auth

import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.tokens.AccessTokenFormat
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.api.ApplicationRolloutStrategyServiceDelegator
import io.featurehub.mr.api.AuthServiceDelegator
import io.featurehub.mr.api.PersonalAccessTokenServiceDelegator
import io.featurehub.mr.api.UserStateServiceDelegator
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonalAccessTokenScope
import spock.lang.Specification
import spock.lang.Unroll

import java.lang.reflect.Method

class TokenAuthenticatorSpec extends Specification {
  AuthenticationRepository repository
  PersonalAccessTokenApi patApi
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
    authenticator = new TokenAuthenticator(repository, patApi)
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

  SessionToken patSession(PersonalAccessTokenScope scope, boolean inGroup = true, boolean mustReset = false) {
    return new SessionToken.Builder()
      .person(person(mustReset))
      .sessionToken(pat)
      .kind(AccessTokenKind.PERSONAL)
      .scope(scope)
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
      PersonalAccessTokenScope.FULL  | 'a GET'        | listTokens  | 'GET'      || 200
      PersonalAccessTokenScope.FULL  | '@ReadScope'   | validate    | 'POST'     || 200
      PersonalAccessTokenScope.FULL  | 'a write'      | saveHidden  | 'PUT'      || 200
      PersonalAccessTokenScope.FULL  | '@SessionOnly' | createToken | 'POST'     || 403
      PersonalAccessTokenScope.FULL  | 'logout'       | logout      | 'GET'      || 403
      PersonalAccessTokenScope.READ  | 'a GET'        | listTokens  | 'GET'      || 200
      PersonalAccessTokenScope.READ  | '@ReadScope'   | validate    | 'POST'     || 200
      PersonalAccessTokenScope.READ  | 'a write'      | saveHidden  | 'PUT'      || 403
      PersonalAccessTokenScope.READ  | '@SessionOnly' | createToken | 'POST'     || 403
      PersonalAccessTokenScope.READ  | 'logout'       | logout      | 'GET'      || 403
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
      repository.getPersonalAccessToken(pat, null) >> patSession(PersonalAccessTokenScope.FULL)
      patApi.isEnabled(orgId) >> false
    when:
      def decision = authenticator.authenticate(pat, listTokens, 'GET', null, true)
    then:
      status(decision) == 401
      (decision as TokenDecision.Rejected).response.entity.toString().contains('turned off')
  }

  def "a token can't get round a forced password reset, even where a session could"() {
    given:
      repository.getPersonalAccessToken(pat, null) >> patSession(PersonalAccessTokenScope.FULL, true, true)
      patApi.isEnabled(orgId) >> true
    expect:
      status(authenticator.authenticate(pat, replaceTempPassword, 'PUT', null, true)) == 401
      status(authenticator.authenticate(pat, listTokens, 'GET', null, false)) == 401
  }

  def "the token of someone in no group is a 403"() {
    given:
      repository.getPersonalAccessToken(pat, null) >> patSession(PersonalAccessTokenScope.FULL, false)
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
      def token = patSession(PersonalAccessTokenScope.READ)
      repository.getPersonalAccessToken(pat, null) >> token
      patApi.isEnabled(orgId) >> true
    when:
      def decision = authenticator.authenticate(pat, listTokens, 'GET', null, true) as TokenDecision.Accepted
    then:
      decision.token.kind == AccessTokenKind.PERSONAL
      decision.token.scope == PersonalAccessTokenScope.READ
      decision.token.tokenId == token.tokenId
      !decision.token.isSession()
  }
}
