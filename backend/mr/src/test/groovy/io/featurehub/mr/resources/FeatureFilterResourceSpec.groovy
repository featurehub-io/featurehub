package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.FeatureFilterApi
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.MatchTypeEnum
import io.featurehub.mr.model.MatchingFilterResult
import io.featurehub.mr.model.MatchingFilterResults
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.utils.PortfolioFeaturePermissionUtils
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class FeatureFilterResourceSpec extends Specification {
  AuthManagerService authManager
  ApplicationApi applicationApi
  FeatureFilterApi featureFilterApi
  FeatureFilterResource resource
  SecurityContext sc
  Person person
  UUID portfolioId
  UUID filterId

  def setup() {
    authManager = Mock()
    applicationApi = Mock()
    featureFilterApi = Mock()
    sc = Mock()
    person = new Person().id(new PersonId().id(UUID.randomUUID())).name("lingling kwong")
    portfolioId = UUID.randomUUID()
    filterId = UUID.randomUUID()

    authManager.from(sc) >> person
    resource = new FeatureFilterResource(authManager, featureFilterApi,
      new PortfolioFeaturePermissionUtils(authManager, applicationApi))
  }

  def "a feature editor who is not a portfolio admin can see the service accounts matching a filter"() {
    given: "the person is neither an org nor portfolio admin but holds application roles in the portfolio"
      authManager.isOrgAdmin(person) >> false
      authManager.isPortfolioAdmin(portfolioId, person) >> false
      applicationApi.personIsFeatureReaderInPortfolio(portfolioId, person.id.id) >> true
      def expected = new MatchingFilterResults().matchingResults([
        new MatchingFilterResult().id(UUID.randomUUID()).name("kwong-pastry-sa")])
    when:
      def result = resource.getMatchingFilters(portfolioId, [filterId], MatchTypeEnum.SERVICEACCOUNTS, sc)
    then:
      1 * featureFilterApi.findServiceAccountsWithFilters(portfolioId, [filterId]) >> expected
      result == expected
  }

  def "a person with no access to the portfolio cannot see matching #matchType"() {
    given:
      authManager.isOrgAdmin(person) >> false
      authManager.isPortfolioAdmin(portfolioId, person) >> false
      applicationApi.personIsFeatureReaderInPortfolio(portfolioId, person.id.id) >> false
    when:
      resource.getMatchingFilters(portfolioId, [filterId], matchType, sc)
    then:
      thrown(ForbiddenException)
      0 * featureFilterApi.findServiceAccountsWithFilters(_, _)
      0 * featureFilterApi.findApplicationsWithFeatureWithFilters(_, _)
    where:
      matchType << [MatchTypeEnum.SERVICEACCOUNTS, MatchTypeEnum.APPLICATIONS]
  }

  def "a portfolio admin can see matching service accounts without an application role"() {
    given:
      authManager.isOrgAdmin(person) >> false
      authManager.isPortfolioAdmin(portfolioId, person) >> true
    when:
      resource.getMatchingFilters(portfolioId, [filterId], MatchTypeEnum.SERVICEACCOUNTS, sc)
    then:
      1 * featureFilterApi.findServiceAccountsWithFilters(portfolioId, [filterId]) >> new MatchingFilterResults()
      0 * applicationApi.personIsFeatureReaderInPortfolio(_, _)
  }
}
