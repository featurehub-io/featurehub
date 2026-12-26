package io.featurehub.mr.resources

import io.featurehub.db.api.SearchApi
import io.featurehub.mr.api.PersonServiceDelegate
import io.featurehub.mr.api.SearchServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.SearchApplication
import io.featurehub.mr.model.SearchFeature
import io.featurehub.mr.model.SearchPersonResult
import io.featurehub.mr.model.SearchResultItem
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.core.SecurityContext
import com.fasterxml.jackson.databind.ObjectMapper
import spock.lang.Specification

import java.time.OffsetDateTime

class SearchResourceSpec extends Specification {
  AuthManagerService authManager
  SearchApi searchApi
  PersonServiceDelegate personSearch
  SearchResource resource
  SecurityContext sc
  UUID ling = UUID.randomUUID()

  def setup() {
    authManager = Mock()
    searchApi = Mock()
    personSearch = Mock()
    sc = Mock()
    authManager.who(sc) >> ling
    // nothing found of any kind, unless a test says otherwise
    searchApi.findAll(*_) >> all()
    resource = new SearchResource(authManager, searchApi, personSearch)
  }

  /** what the search API finds: nothing of each kind not given */
  static SearchApi.All all(Map<String, SearchApi.Found> found = [:]) {
    def none = new SearchApi.Found([], false)
    return new SearchApi.All(found.features ?: none, found.applications ?: none, found.serviceAccounts ?: none,
      found.applicationStrategies ?: none, found.portfolioStrategies ?: none, found.featureGroups ?: none,
      found.scheduledRollouts ?: none)
  }

  SearchServiceDelegate.SearchHolder holder(UUID portfolioId = null, Integer max = null) {
    def h = new SearchServiceDelegate.SearchHolder()
    h.portfolioId = portfolioId
    h.max = max
    return h
  }

  def "features and applications are looked for as the caller, in the portfolio asked for"() {
    given:
      def bakery = UUID.randomUUID()
      def feature = new SearchFeature().key('keep_silent')
      def app = new SearchApplication().name('Char Siu')
    when:
      def found = resource.search('  silent  ', holder(bakery, 3), sc)
    then: "the text is trimmed, and the caller and portfolio passed on"
      1 * searchApi.findAll(ling, 'silent', bakery, 3) >> all(
        features: new SearchApi.Found([feature], true), applications: new SearchApi.Found([app], false))
    and: "people belong to the organisation, so they are looked for too"
      1 * personSearch.findPeople(_, sc) >> new SearchPersonResult().people([])
      found.features == [feature]
      found.moreFeatures
      found.applications == [app]
      !found.moreApplications
  }

  def "service accounts, strategies, feature groups and scheduled rollouts are looked for as the caller, in the portfolio asked for"() {
    given:
      def bakery = UUID.randomUUID()
      def item = { String name -> new SearchResultItem().id(UUID.randomUUID()).name(name) }
      def sa = item('kwong pastry sdk')
      def appStrategy = item('isaan only')
      def portfolioStrategy = item('khon kaen')
      def group = item('tofu tuesdays')
      def rollout = item('kwong hours')
    when:
      def found = resource.search('kwong', holder(bakery, 4), sc)
    then:
      1 * searchApi.findAll(ling, 'kwong', bakery, 4) >> all(
        serviceAccounts: new SearchApi.Found([sa], true),
        applicationStrategies: new SearchApi.Found([appStrategy], false),
        portfolioStrategies: new SearchApi.Found([portfolioStrategy], true),
        featureGroups: new SearchApi.Found([group], false),
        scheduledRollouts: new SearchApi.Found([rollout], true))
      1 * personSearch.findPeople(_, sc) >> new SearchPersonResult().people([])
      found.serviceAccounts == [sa]
      found.moreServiceAccounts
      found.applicationStrategies == [appStrategy]
      !found.moreApplicationStrategies
      found.portfolioStrategies == [portfolioStrategy]
      found.morePortfolioStrategies
      found.featureGroups == [group]
      !found.moreFeatureGroups
      found.scheduledRollouts == [rollout]
      found.moreScheduledRollouts
  }

  def "someone who may not search for people gets none, and is told so"() {
    when:
      def found = resource.search('orm', holder(), sc)
    then:
      1 * personSearch.findPeople(_, sc) >> { throw new ForbiddenException() }
      found.people.isEmpty()
      !found.peopleSearched
      !found.morePeople
  }

  def "people come from the person search, as people only, with nothing but their names and emails"() {
    given:
      def orm = person('Orm Kornaphat', 'orm@kwongpastry.com')
      def ormkorn = person('Ormkorn', 'ormkorn@kwongpastry.com')
      def archived = person('Orm (left)', 'orm.old@kwongpastry.com').whenArchived(OffsetDateTime.now())
      def robot = person('Orm bot', 'orm-bot@kwongpastry.com').personType(PersonType.SERVICEACCOUNT)
      PersonServiceDelegate.FindPeopleHolder asked = null
    when:
      def found = resource.search('orm', holder(null, 1), sc)
    then:
      1 * personSearch.findPeople(_, sc) >> { args ->
        asked = args[0]
        new SearchPersonResult().people([archived, robot, orm, ormkorn])
      }
      asked.filter == 'orm'
      asked.personTypes == [PersonType.PERSON]
      asked.pageSize == 2
      !asked.includeGroups
      !asked.includeDeactivated
      !asked.includeLastLoggedIn
      found.peopleSearched
      found.people*.email == ['orm@kwongpastry.com']
      found.people[0].name == 'Orm Kornaphat'
      found.people[0].id == orm.id.id
      // only these: never the person search's own fields (type, groups, when they last signed in)
      new ObjectMapper().convertValue(found.people[0], Map).findAll { it.value != null }.keySet() == ['id', 'name', 'email'] as Set
      found.morePeople
  }

  def "a search that is too short or too long, or asks for too many, is refused"() {
    when:
      resource.search(q, holder(null, max), sc)
    then:
      thrown(BadRequestException)
      0 * searchApi._
      0 * personSearch._
    where:
      q          | max
      ' l '      | null
      'x' * 101  | null
      'ling'     | 0
      'ling'     | 21
  }

  Person person(String name, String email) {
    return new Person().id(new PersonId().id(UUID.randomUUID())).name(name).email(email).personType(PersonType.PERSON)
  }
}
