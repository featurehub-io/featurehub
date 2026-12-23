package io.featurehub.mr.rest

import io.featurehub.db.api.Opts
import io.featurehub.db.api.ServiceAccountApi
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.db.api.FillOpts
import io.featurehub.mr.api.ServiceAccountServiceDelegate
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.ServiceAccount
import io.featurehub.mr.resources.ApiKeysScreenConfig
import io.featurehub.mr.resources.ServiceAccountResource
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class ServiceAccountResourceSpec extends Specification {
  AuthManagerService authManager
  ServiceAccountApi serviceAccountApi
  ServiceAccountResource resource
  ApiKeysScreenConfig apiKeysScreenConfig
  SecurityContext ctx
  Person ling
  UUID saId
  UUID portfolioId

  def setup() {
    authManager = Mock()
    serviceAccountApi = Mock()
    apiKeysScreenConfig = Mock()
    ctx = Mock()
    ling = new Person().name('lingling kwong')
    saId = UUID.randomUUID()
    portfolioId = UUID.randomUUID()
    authManager.from(ctx) >> ling
    resource = new ServiceAccountResource(authManager, serviceAccountApi, apiKeysScreenConfig)
  }

  def "the admin of the service account's portfolio can delete it"() {
    given:
      serviceAccountApi.get(saId, Opts.empty()) >> new ServiceAccount().id(saId).name('omu&co').portfolioId(portfolioId)
      authManager.isPortfolioAdmin(portfolioId, ling) >> true
      authManager.isOrgAdmin(ling) >> false
    when:
      def result = resource.deleteServiceAccount(saId, ctx)
    then:
      result
      1 * serviceAccountApi.delete(ling, saId) >> true
  }

  def "an org admin can delete a service account"() {
    given:
      serviceAccountApi.get(saId, Opts.empty()) >> new ServiceAccount().id(saId).name('omu&co').portfolioId(portfolioId)
      authManager.isPortfolioAdmin(portfolioId, ling) >> false
      authManager.isOrgAdmin(ling) >> true
    when:
      def result = resource.deleteServiceAccount(saId, ctx)
    then:
      result
      1 * serviceAccountApi.delete(ling, saId) >> true
  }

  def "someone who is neither the portfolio's admin nor an org admin cannot delete it"() {
    given:
      serviceAccountApi.get(saId, Opts.empty()) >> new ServiceAccount().id(saId).name('omu&co').portfolioId(portfolioId)
      authManager.isPortfolioAdmin(_, ling) >> false
      authManager.isOrgAdmin(ling) >> false
    when:
      resource.deleteServiceAccount(saId, ctx)
    then:
      thrown(ForbiddenException)
      0 * serviceAccountApi.delete(_, _)
  }

  def "the admin check is made on the portfolio, not on the service account's id"() {
    given:
      serviceAccountApi.get(saId, Opts.empty()) >> new ServiceAccount().id(saId).name('omu&co').portfolioId(portfolioId)
      authManager.isOrgAdmin(ling) >> false
    when:
      resource.deleteServiceAccount(saId, ctx)
    then:
      1 * authManager.isPortfolioAdmin(portfolioId, ling) >> true
      0 * authManager.isPortfolioAdmin(saId, _)
      1 * serviceAccountApi.delete(ling, saId) >> true
  }

  def "deleting a service account that doesn't exist is not found"() {
    given:
      serviceAccountApi.get(saId, Opts.empty()) >> null
    when:
      resource.deleteServiceAccount(saId, ctx)
    then:
      thrown(NotFoundException)
      0 * serviceAccountApi.delete(_, _)
  }

  def "the API Keys screen gets the service accounts the person can see, by name, and the host's settings for the screen"() {
    given:
      authManager.isPortfolioGroupMember(portfolioId, ling) >> true
      def appId = UUID.randomUUID()
      def holder = new ServiceAccountServiceDelegate.GetApiKeysInPortfolioHolder(
        filter: 'kwong', applicationId: appId, includePermissions: true, includeSdkUrls: true)
    when:
      def result = resource.getApiKeysInPortfolio(portfolioId, holder, ctx)
    then:
      1 * serviceAccountApi.search(portfolioId, 'kwong', appId, ling, { Opts o ->
        o.contains(FillOpts.ServiceAccountPermissionFilter) && o.contains(FillOpts.Permissions) && o.contains(FillOpts.SdkURL)
      }) >> [new ServiceAccount().id(UUID.randomUUID()).name('orm'), new ServiceAccount().id(UUID.randomUUID()).name('fiona')]
      1 * apiKeysScreenConfig.config(portfolioId, appId, ling) >> [chago: true]
      result.serviceAccounts*.name == ['fiona', 'orm']
      result.config == [chago: true]
  }

  def "the API Keys screen still only gets the service account environments the person can see when they ask for no permissions"() {
    given:
      authManager.isPortfolioGroupMember(portfolioId, ling) >> true
      def holder = new ServiceAccountServiceDelegate.GetApiKeysInPortfolioHolder()
    when:
      def result = resource.getApiKeysInPortfolio(portfolioId, holder, ctx)
    then:
      1 * serviceAccountApi.search(portfolioId, null, null, ling, { Opts o ->
        o.contains(FillOpts.ServiceAccountPermissionFilter) && !o.contains(FillOpts.Permissions) && !o.contains(FillOpts.SdkURL)
      }) >> []
      1 * apiKeysScreenConfig.config(portfolioId, null, ling) >> [:]
      result.serviceAccounts == []
      result.config == [:]
  }

  def "only a member of the portfolio or an org admin can list its service accounts, by either operation"() {
    given:
      authManager.isPortfolioGroupMember(portfolioId, ling) >> member
      authManager.isOrgAdmin(ling) >> orgAdmin
      serviceAccountApi.search(portfolioId, null, null, ling, _) >> [new ServiceAccount().name('chago')]
      apiKeysScreenConfig.config(portfolioId, null, ling) >> [:]
    expect:
      resource.searchServiceAccountsInPortfolio(portfolioId,
        new ServiceAccountServiceDelegate.SearchServiceAccountsInPortfolioHolder(), ctx)*.name == ['chago']
      resource.getApiKeysInPortfolio(portfolioId,
        new ServiceAccountServiceDelegate.GetApiKeysInPortfolioHolder(), ctx).serviceAccounts*.name == ['chago']
    where:
      member | orgAdmin
      true   | false
      false  | true
      true   | true
  }

  def "someone outside the portfolio is refused its service accounts"() {
    given:
      authManager.isPortfolioGroupMember(portfolioId, ling) >> false
      authManager.isOrgAdmin(ling) >> false
    when:
      resource.searchServiceAccountsInPortfolio(portfolioId,
        new ServiceAccountServiceDelegate.SearchServiceAccountsInPortfolioHolder(), ctx)
    then:
      thrown(ForbiddenException)
      0 * serviceAccountApi.search(*_)
  }

  def "someone outside the portfolio is refused its API keys and the screen's settings"() {
    given:
      authManager.isPortfolioGroupMember(portfolioId, ling) >> false
      authManager.isOrgAdmin(ling) >> false
    when:
      resource.getApiKeysInPortfolio(portfolioId,
        new ServiceAccountServiceDelegate.GetApiKeysInPortfolioHolder(), ctx)
    then:
      thrown(ForbiddenException)
      0 * serviceAccountApi.search(*_)
      0 * apiKeysScreenConfig.config(*_)
  }
}
