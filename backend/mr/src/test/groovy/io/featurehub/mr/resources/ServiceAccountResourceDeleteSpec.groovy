package io.featurehub.mr.resources

import io.featurehub.db.api.ServiceAccountApi
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.ServiceAccount
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * A service account is deleted by its own id, so the caller must administer the portfolio the account belongs to.
 */
class ServiceAccountResourceDeleteSpec extends Specification {
  AuthManagerService authManager
  ServiceAccountApi serviceAccountApi
  ServiceAccountResource resource
  SecurityContext ctx
  Person fiona = new Person().id(new PersonId().id(UUID.randomUUID())).name("fiona")
  UUID saId = UUID.randomUUID()
  UUID portfolioId = UUID.randomUUID()

  def setup() {
    authManager = Mock()
    serviceAccountApi = Mock()
    ctx = Mock()
    authManager.from(ctx) >> fiona
    resource = new ServiceAccountResource(authManager, serviceAccountApi)
  }

  def "an admin of the account's portfolio can delete it"() {
    given:
      serviceAccountApi.get(saId, _) >> new ServiceAccount().id(saId).portfolioId(portfolioId)
      authManager.isPortfolioAdmin(portfolioId, fiona) >> true
    when:
      def result = resource.deleteServiceAccount(saId, ctx)
    then:
      1 * serviceAccountApi.delete(fiona, saId) >> true
      result
  }

  def "an org admin can delete it"() {
    given:
      serviceAccountApi.get(saId, _) >> new ServiceAccount().id(saId).portfolioId(portfolioId)
      authManager.isPortfolioAdmin(portfolioId, fiona) >> false
      authManager.isOrgAdmin(fiona) >> true
    when:
      def result = resource.deleteServiceAccount(saId, ctx)
    then:
      1 * serviceAccountApi.delete(fiona, saId) >> true
      result
  }

  def "someone who doesn't administer the account's portfolio cannot delete it"() {
    given:
      serviceAccountApi.get(saId, _) >> new ServiceAccount().id(saId).portfolioId(portfolioId)
      authManager.isPortfolioAdmin(portfolioId, fiona) >> false
      authManager.isOrgAdmin(fiona) >> false
    when:
      resource.deleteServiceAccount(saId, ctx)
    then:
      thrown(ForbiddenException)
      0 * serviceAccountApi.delete(*_)
  }

  def "an account that doesn't exist is not found"() {
    given:
      serviceAccountApi.get(saId, _) >> null
    when:
      resource.deleteServiceAccount(saId, ctx)
    then:
      thrown(NotFoundException)
      0 * serviceAccountApi.delete(*_)
  }
}
