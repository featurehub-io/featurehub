package io.featurehub.mr.resources

import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonApi
import io.featurehub.db.api.ServiceAccountApi
import io.featurehub.mr.api.PersonServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonStatus
import io.featurehub.mr.model.PersonType
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * A group member manager (GROUP_MEMBER_MANAGER in some portfolio, but no admin) adds people to the groups they
 * manage, so they have to be able to find them. They get names and emails only: never groups, deactivated people,
 * last-login times or registration tokens.
 */
class GroupMemberManagerPeopleSearchSpec extends Specification {
  PersonApi personApi
  GroupApi groupApi
  AuthManagerService authManager
  SecurityContext ctx
  PersonResource personResource

  Person manager = new Person().id(new PersonId().id(UUID.randomUUID())).email("ormkorn@omu.example")
  Person nobody = new Person().id(new PersonId().id(UUID.randomUUID())).email("fiona@omu.example")
  Person noGroups = new Person().id(new PersonId().id(UUID.randomUUID())).email("uni@isaan.example")

  def setup() {
    personApi = Mock()
    groupApi = Mock()
    authManager = Mock()
    ctx = Mock()
    personResource = new PersonResource(personApi, groupApi, Mock(ServiceAccountApi), authManager)

    authManager.isAnyAdmin(manager.id.id) >> false
    authManager.isAnyAdmin(nobody.id.id) >> false
    authManager.isOrgAdmin(_ as Person) >> false
    authManager.isOrgAdmin(_ as UUID) >> false
    groupApi.isGroupMemberManagerInAnyPortfolio(manager.id.id) >> true
    groupApi.isGroupMemberManagerInAnyPortfolio(nobody.id.id) >> false
    personApi.superuserIds() >> ([] as Set)
  }

  private static PersonServiceDelegate.FindPeopleHolder everything() {
    def holder = new PersonServiceDelegate.FindPeopleHolder()
    holder.includeGroups = true
    holder.countGroups = true
    holder.includeDeactivated = true
    holder.includeLastLoggedIn = true
    holder.personTypes = [PersonType.PERSON, PersonType.SERVICEACCOUNT]
    holder.filter = "kwong"
    holder.status = PersonStatus.INVITED
    return holder
  }

  def "someone who is neither an admin nor a group member manager cannot search for people"() {
    given:
      authManager.from(ctx) >> nobody
    when:
      personResource.findPeople(everything(), ctx)
    then:
      thrown(ForbiddenException)
      0 * personApi.search(*_)
  }

  def "a group member manager can search, but only for people and only their names and emails"() {
    given:
      authManager.from(ctx) >> manager
      Opts usedOpts
      Set usedTypes
    when:
      personResource.findPeople(everything(), ctx)
    then:
      1 * personApi.search("kwong", _, _, _, _, _, _, _, null) >> { args ->
        usedTypes = args[4] as Set
        usedOpts = args[6] as Opts
        new PersonApi.PersonPagination(0, [], [], [], [])
      }
    and:
      usedTypes == [PersonType.PERSON] as Set
      !usedOpts.contains(FillOpts.Groups)
      !usedOpts.contains(FillOpts.CountGroups)
      !usedOpts.contains(FillOpts.Archived)
      !usedOpts.contains(FillOpts.PersonLastLoggedIn)
  }

  def "a group member manager never gets registration tokens, even for people in no group"() {
    given:
      authManager.from(ctx) >> manager
      personApi.groupPortfolioIds(noGroups.id.id) >> ([] as Set)
      personApi.search(*_) >> new PersonApi.PersonPagination(1, [], [noGroups],
        [new PersonApi.PersonToken("char-siu", noGroups.id.id)], [])
    when:
      def result = personResource.findPeople(everything(), ctx)
    then:
      result.people*.email == ["uni@isaan.example"]
      result.outstandingRegistrations.isEmpty()
  }
}
