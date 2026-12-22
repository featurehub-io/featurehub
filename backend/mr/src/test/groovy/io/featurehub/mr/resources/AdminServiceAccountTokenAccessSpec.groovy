package io.featurehub.mr.resources

import io.featurehub.db.api.CreatedServicePerson
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.PersonApi
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.ServiceAccountApi
import io.featurehub.db.api.tokens.AccessTokenKind
import io.featurehub.mr.api.PersonServiceDelegate
import io.featurehub.mr.api.PersonalAccessTokenServiceDelegate
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.auth.SessionToken
import io.featurehub.mr.model.CreatePersonDetails
import io.featurehub.mr.model.CreatePersonalAccessToken
import io.featurehub.mr.model.CreatedPersonalAccessToken
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification
import spock.lang.Unroll

import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Who may create, list and revoke an admin service account's tokens. A superadmin may for anyone's (but creates them
 * only for admin service accounts). Another admin may for an admin service account they may manage: it isn't a
 * superadmin, it is in at least one group, and every group it is in belongs to a portfolio they administer. A token
 * of an account in no group would get whatever groups it is put in later, so only a superadmin may handle those.
 */
class AdminServiceAccountTokenAccessSpec extends Specification {
  PersonApi personApi
  GroupApi groupApi
  AuthManagerService authManager
  PersonalAccessTokenApi tokenApi
  PersonalAccessTokenResource tokenResource
  PersonResource personResource
  SecurityContext ctx

  UUID portfolioIsaan = UUID.randomUUID()
  UUID portfolioOmu = UUID.randomUUID()
  UUID isaanGroup = UUID.randomUUID()

  Person superuser = person('kornaphat@omu.example', PersonType.PERSON)
  Person isaanAdmin = person('lingling@isaan.example', PersonType.PERSON)
  Person member = person('uni@isaan.example', PersonType.PERSON)
  Person isaanBot = person(null, PersonType.SERVICEACCOUNT)
  Person bothBot = person(null, PersonType.SERVICEACCOUNT)
  Person omuBot = person(null, PersonType.SERVICEACCOUNT)
  Person noGroupBot = person(null, PersonType.SERVICEACCOUNT)
  Person superBot = person(null, PersonType.SERVICEACCOUNT)
  Person isaanPerson = person('juad@isaan.example', PersonType.PERSON)

  Map<String, Person> targets

  private static Person person(String email, PersonType type) {
    new Person().id(new PersonId().id(UUID.randomUUID())).email(email).personType(type)
  }

  def setup() {
    personApi = Mock()
    groupApi = Mock()
    authManager = Mock()
    tokenApi = Mock()
    ctx = Mock()
    tokenResource = new PersonalAccessTokenResource(authManager, tokenApi, personApi)
    personResource = new PersonResource(personApi, groupApi, Mock(ServiceAccountApi), authManager)

    targets = [isaanBot: isaanBot, bothBot: bothBot, omuBot: omuBot, noGroupBot: noGroupBot, superBot: superBot,
               isaanPerson: isaanPerson]
    targets.values().each { p -> personApi.get(p.id.id, _) >> p }

    [superuser, superBot].each { p ->
      authManager.isOrgAdmin(p) >> true
      authManager.isOrgAdmin(p.id.id) >> true
    }
    authManager.isOrgAdmin(_ as Person) >> false
    authManager.isOrgAdmin(_ as UUID) >> false

    authManager.isAnyAdmin(superuser.id.id) >> true
    authManager.isAnyAdmin(isaanAdmin.id.id) >> true
    authManager.isAnyAdmin(_ as UUID) >> false
    authManager.isAnyAdmin(superuser) >> true
    authManager.isAnyAdmin(isaanAdmin) >> true
    authManager.isAnyAdmin(_ as Person) >> false

    authManager.isPortfolioAdmin(portfolioIsaan, isaanAdmin.id.id) >> true
    authManager.isPortfolioAdmin(_ as UUID, _ as UUID) >> false

    personApi.groupPortfolioIds(isaanBot.id.id) >> ([portfolioIsaan] as Set)
    personApi.groupPortfolioIds(bothBot.id.id) >> ([portfolioIsaan, portfolioOmu] as Set)
    personApi.groupPortfolioIds(omuBot.id.id) >> ([portfolioOmu] as Set)
    personApi.groupPortfolioIds(noGroupBot.id.id) >> ([] as Set)
    personApi.groupPortfolioIds(superBot.id.id) >> ([] as Set)
    personApi.groupPortfolioIds(isaanPerson.id.id) >> ([portfolioIsaan] as Set)
  }

  private void signedInAs(Person caller) {
    authManager.from(ctx) >> caller
    authManager.who(ctx) >> caller.id.id
    ctx.getUserPrincipal() >> new AuthHolder(new SessionToken.Builder().person(caller).sessionToken('kwong-pastry').build())
  }

  private void usingTokenOf(Person caller) {
    authManager.from(ctx) >> caller
    authManager.who(ctx) >> caller.id.id
    ctx.getUserPrincipal() >> new AuthHolder(new SessionToken.Builder().person(caller)
      .sessionToken('fhp_chago').kind(AccessTokenKind.PERSONAL).build())
  }

  private static CreatePersonalAccessToken request() {
    new CreatePersonalAccessToken().name('isaan pipeline').scopes(['read', 'features'])
      .expiresAt(OffsetDateTime.of(2027, 3, 1, 0, 0, 0, 0, ZoneOffset.UTC))
  }

  private static CreatedPersonalAccessToken created() {
    new CreatedPersonalAccessToken().id(UUID.randomUUID()).name('isaan pipeline').token('fhp_tofu')
  }

  /** calls one of the token operations on [target], returning normally when it was allowed */
  private void call(String operation, Person target) {
    def id = target.id.id
    switch (operation) {
      case 'create':
        tokenResource.createPersonAccessToken(id, request(), ctx)
        break
      case 'list':
        tokenResource.listPersonAccessTokens(id, new PersonalAccessTokenServiceDelegate.ListPersonAccessTokensHolder(), ctx)
        break
      case 'revoke':
        tokenResource.revokePersonAccessToken(id, UUID.randomUUID(), ctx)
        break
      case 'revokeAll':
        tokenResource.revokeAllPersonAccessTokens(id, ctx)
        break
    }
  }

  @Unroll
  def "an admin of the only portfolio an admin service account is in may #operation its tokens"() {
    given:
      signedInAs(isaanAdmin)
      tokenApi.createForAdminServiceAccount(*_) >> created()
      tokenApi.revoke(*_) >> true
    when:
      call(operation, isaanBot)
    then:
      noExceptionThrown()
    where:
      operation << ['create', 'list', 'revoke', 'revokeAll']
  }

  @Unroll
  def "a portfolio admin may not #operation the tokens of #targetName"() {
    given:
      signedInAs(isaanAdmin)
    when:
      call(operation, targets[targetName])
    then:
      thrown(ForbiddenException)
      0 * tokenApi.createForAdminServiceAccount(*_)
      0 * tokenApi.list(*_)
      0 * tokenApi.revoke(*_)
      0 * tokenApi.revokeAll(*_)
    where:
      [operation, targetName] << [
        ['create', 'list', 'revoke', 'revokeAll'],
        // in a group of a portfolio they don't administer; in no group; a superadmin; a person (only a superadmin)
        ['bothBot', 'omuBot', 'noGroupBot', 'superBot', 'isaanPerson']
      ].combinations()
  }

  @Unroll
  def "someone who isn't an admin may not #operation an admin service account's tokens"() {
    given:
      signedInAs(member)
    when:
      call(operation, isaanBot)
    then:
      thrown(ForbiddenException)
      0 * tokenApi.createForAdminServiceAccount(*_)
      0 * tokenApi.list(*_)
      0 * tokenApi.revoke(*_)
      0 * tokenApi.revokeAll(*_)
    where:
      operation << ['create', 'list', 'revoke', 'revokeAll']
  }

  @Unroll
  def "a superadmin may #operation the tokens of #targetName"() {
    given:
      signedInAs(superuser)
      tokenApi.createForAdminServiceAccount(*_) >> created()
      tokenApi.revoke(*_) >> true
    when:
      call(operation, targets[targetName])
    then:
      noExceptionThrown()
    where:
      [operation, targetName] << [
        ['create', 'list', 'revoke', 'revokeAll'],
        ['isaanBot', 'bothBot', 'noGroupBot', 'superBot']
      ].combinations()
  }

  @Unroll
  def "a superadmin may #operation a person's tokens, as before"() {
    given:
      signedInAs(superuser)
      tokenApi.revoke(*_) >> true
    when:
      call(operation, isaanPerson)
    then:
      noExceptionThrown()
    where:
      operation << ['list', 'revoke', 'revokeAll']
  }

  def "no one may create a token that acts as a person, not even a superadmin"() {
    given:
      signedInAs(superuser)
    when:
      call('create', isaanPerson)
    then:
      def e = thrown(ForbiddenException)
      e.message.contains('admin service account')
      0 * tokenApi.createForAdminServiceAccount(*_)
  }

  def "an unknown person is not found for a superadmin"() {
    given:
      def unknown = person(null, PersonType.SERVICEACCOUNT)
      personApi.get(unknown.id.id, _) >> null
      signedInAs(superuser)
    when:
      tokenResource.listPersonAccessTokens(unknown.id.id, new PersonalAccessTokenServiceDelegate.ListPersonAccessTokensHolder(), ctx)
    then:
      thrown(NotFoundException)
  }

  def "a portfolio admin asking for an unknown person is refused, so it doesn't say whether they exist"() {
    given:
      def unknown = person(null, PersonType.SERVICEACCOUNT)
      personApi.get(unknown.id.id, _) >> null
      signedInAs(isaanAdmin)
    when:
      tokenResource.listPersonAccessTokens(unknown.id.id, new PersonalAccessTokenServiceDelegate.ListPersonAccessTokensHolder(), ctx)
    then:
      thrown(ForbiddenException)
  }

  def "creating gives the account a token with the name, scopes and expiry asked for"() {
    given:
      signedInAs(isaanAdmin)
      def made = created()
    when:
      def result = tokenResource.createPersonAccessToken(isaanBot.id.id, request(), ctx)
    then:
      1 * tokenApi.createForAdminServiceAccount(isaanBot.id.id, 'isaan pipeline', ['read', 'features'],
        request().expiresAt.toInstant()) >> made
      result == made
  }

  def "a token can't create a token, even a superadmin's"() {
    given:
      usingTokenOf(superuser)
    when:
      call('create', isaanBot)
    then:
      thrown(ForbiddenException)
      0 * tokenApi.createForAdminServiceAccount(*_)
  }

  @Unroll
  def "a refused create is a #status, not an error: #refusal.class.simpleName"() {
    given:
      signedInAs(superuser)
    when:
      call('create', isaanBot)
    then:
      1 * tokenApi.createForAdminServiceAccount(*_) >> { throw refusal }
      def e = thrown(WebApplicationException)
      e.response.status == status
    where:
      refusal                                                            | status
      new PersonalAccessTokenApi.TokensDisabledException()               | 403
      new PersonalAccessTokenApi.ScopeNotAllowedException(['full'] as Set) | 403
      new PersonalAccessTokenApi.NameInUseException()                    | 409
      new PersonalAccessTokenApi.TooManyTokensException(20)              | 409
      new PersonalAccessTokenApi.InvalidExpiryException('too late')      | 400
      new PersonalAccessTokenApi.UnknownScopeException(['juad'] as Set)  | 400
  }

  def "a portfolio admin may not reset the token of an admin service account in no group"() {
    given:
      signedInAs(isaanAdmin)
    when:
      personResource.resetSecurityToken(noGroupBot.id.id, ctx)
    then:
      thrown(ForbiddenException)
      0 * personApi.resetServicePersonToken(_)
  }

  def "a superadmin may reset the token of an admin service account in no group, and is told when it expires"() {
    given:
      signedInAs(superuser)
      def expires = OffsetDateTime.of(2027, 12, 22, 0, 0, 0, 0, ZoneOffset.UTC)
    when:
      def result = personResource.resetSecurityToken(noGroupBot.id.id, ctx)
    then:
      1 * personApi.resetServicePersonToken(noGroupBot.id.id) >> new CreatedServicePerson(noGroupBot, 'abu-chicken', expires)
      result.token == 'abu-chicken'
      result.whenTokenExpires == expires
  }

  def "a portfolio admin may not create an admin service account in none of their groups"() {
    given:
      signedInAs(isaanAdmin)
      // the groups asked for aren't ones they may add people to, so none are left
      groupApi.groupsCurrentUserCanAddUsersTo(isaanAdmin.id.id, _) >> []
    when:
      personResource.createPerson(new CreatePersonDetails().name('Fwend bot').personType(PersonType.SERVICEACCOUNT)
        .groupIds(groups), new PersonServiceDelegate.CreatePersonHolder(), ctx)
    then:
      def e = thrown(WebApplicationException)
      e.response.status == 400
      0 * personApi.createServicePerson(*_)
    where:
      groups << [[], [UUID.randomUUID()]]
  }

  def "a portfolio admin may create an admin service account in one of their groups, and is told when its token expires"() {
    given:
      signedInAs(isaanAdmin)
      groupApi.groupsCurrentUserCanAddUsersTo(isaanAdmin.id.id, [isaanGroup]) >> [isaanGroup]
      def expires = OffsetDateTime.of(2027, 12, 22, 0, 0, 0, 0, ZoneOffset.UTC)
    when:
      def result = personResource.createPerson(new CreatePersonDetails().name('Isaan bot')
        .personType(PersonType.SERVICEACCOUNT).groupIds([isaanGroup]), new PersonServiceDelegate.CreatePersonHolder(), ctx)
    then:
      1 * personApi.createServicePerson('Isaan bot', isaanAdmin.id.id) >> new CreatedServicePerson(isaanBot, 'char-siu', expires)
      1 * groupApi.addPersonsToGroup(isaanGroup, [isaanBot.id.id], isaanAdmin.id.id, _) >> new Group()
      result.token == 'char-siu'
      result.whenTokenExpires == expires
  }

  def "a portfolio admin's account whose groups all went before it could join one is removed again, with its token"() {
    given:
      signedInAs(isaanAdmin)
      def bot = new Person().id(isaanBot.id).email('isaan-bot@admin.sa.featurehub.io').personType(PersonType.SERVICEACCOUNT)
      groupApi.groupsCurrentUserCanAddUsersTo(isaanAdmin.id.id, [isaanGroup]) >> [isaanGroup]
    when:
      personResource.createPerson(new CreatePersonDetails().name('Isaan bot')
        .personType(PersonType.SERVICEACCOUNT).groupIds([isaanGroup]), new PersonServiceDelegate.CreatePersonHolder(), ctx)
    then:
      1 * personApi.createServicePerson('Isaan bot', isaanAdmin.id.id) >> new CreatedServicePerson(bot, 'orm')
      // the group was deleted after it was checked
      1 * groupApi.addPersonsToGroup(isaanGroup, [isaanBot.id.id], isaanAdmin.id.id, _) >> null
      // archiving it revokes its token too
      1 * personApi.delete('isaan-bot@admin.sa.featurehub.io', true) >> true
      def e = thrown(WebApplicationException)
      e.response.status == 400
  }

  def "a portfolio admin's account that joins one of its groups is kept, even when another went"() {
    given:
      signedInAs(isaanAdmin)
      def gone = UUID.randomUUID()
      groupApi.groupsCurrentUserCanAddUsersTo(isaanAdmin.id.id, [gone, isaanGroup]) >> [gone, isaanGroup]
    when:
      def result = personResource.createPerson(new CreatePersonDetails().name('Isaan bot')
        .personType(PersonType.SERVICEACCOUNT).groupIds([gone, isaanGroup]), new PersonServiceDelegate.CreatePersonHolder(), ctx)
    then:
      1 * personApi.createServicePerson('Isaan bot', isaanAdmin.id.id) >> new CreatedServicePerson(isaanBot, 'lingling')
      1 * groupApi.addPersonsToGroup(gone, [isaanBot.id.id], isaanAdmin.id.id, _) >> null
      1 * groupApi.addPersonsToGroup(isaanGroup, [isaanBot.id.id], isaanAdmin.id.id, _) >> new Group()
      0 * personApi.delete(*_)
      result.token == 'lingling'
  }

  def "a superadmin's account is kept when its groups went, as a superadmin may make one in no group"() {
    given:
      signedInAs(superuser)
      groupApi.groupsCurrentUserCanAddUsersTo(superuser.id.id, [isaanGroup]) >> [isaanGroup]
    when:
      def result = personResource.createPerson(new CreatePersonDetails().name('Ormkorn bot')
        .personType(PersonType.SERVICEACCOUNT).groupIds([isaanGroup]), new PersonServiceDelegate.CreatePersonHolder(), ctx)
    then:
      1 * personApi.createServicePerson('Ormkorn bot', superuser.id.id) >> new CreatedServicePerson(noGroupBot, 'sirilak')
      1 * groupApi.addPersonsToGroup(isaanGroup, [noGroupBot.id.id], superuser.id.id, _) >> null
      0 * personApi.delete(*_)
      result.token == 'sirilak'
  }

  def "a superadmin may create an admin service account in no group"() {
    given:
      signedInAs(superuser)
    when:
      def result = personResource.createPerson(new CreatePersonDetails().name('Ormkorn bot')
        .personType(PersonType.SERVICEACCOUNT), new PersonServiceDelegate.CreatePersonHolder(), ctx)
    then:
      1 * personApi.createServicePerson('Ormkorn bot', superuser.id.id) >> new CreatedServicePerson(noGroupBot, 'keep-silent')
      result.token == 'keep-silent'
  }
}
