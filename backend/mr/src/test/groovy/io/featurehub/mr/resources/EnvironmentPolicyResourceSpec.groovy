package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.EnvironmentPolicyApi
import io.featurehub.mr.api.EnvironmentPolicyServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicyHistoryResult
import io.featurehub.mr.model.OptionalAnemicPerson
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.UpdateEnvironmentPolicy
import io.featurehub.mr.utils.PortfolioFeaturePermissionUtils
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * Only portfolio admins and superusers change a portfolio's environment policies or read their history. Anyone with
 * access to an application in the portfolio can list them.
 */
class EnvironmentPolicyResourceSpec extends Specification {
  AuthManagerService authManager
  ApplicationApi applicationApi
  EnvironmentPolicyApi policyApi
  EnvironmentPolicyResource resource
  SecurityContext sc
  Person ling
  UUID portfolioId
  UUID policyId

  def setup() {
    authManager = Mock()
    applicationApi = Mock()
    policyApi = Mock()
    sc = Mock()
    ling = new Person().id(new PersonId().id(UUID.randomUUID())).name("lingling kwong")
    portfolioId = UUID.randomUUID()
    policyId = UUID.randomUUID()
    authManager.from(sc) >> ling
    resource = new EnvironmentPolicyResource(authManager, policyApi, new PortfolioFeaturePermissionUtils(authManager, applicationApi))
  }

  void role(boolean superuser, boolean portfolioAdmin, boolean reader) {
    authManager.isOrgAdmin(ling) >> superuser
    authManager.isPortfolioAdmin(portfolioId, ling) >> portfolioAdmin
    applicationApi.personIsFeatureReaderInPortfolio(portfolioId, ling.id.id) >> reader
    applicationApi.personIsFeatureCreatorInPortfolio(portfolioId, ling.id.id) >> reader
  }

  static EnvironmentPolicyServiceDelegate.DeleteEnvironmentPolicyHolder removal(UUID replacementId = null) {
    def holder = new EnvironmentPolicyServiceDelegate.DeleteEnvironmentPolicyHolder()
    holder.replacementId = replacementId
    return holder
  }

  void invoke(String call) {
    switch (call) {
      case "create": resource.createEnvironmentPolicy(portfolioId, new CreateEnvironmentPolicy().name("isaan"), sc); break
      case "update": resource.updateEnvironmentPolicy(portfolioId, policyId, new UpdateEnvironmentPolicy().name("isaan").version(1), sc); break
      case "delete": resource.deleteEnvironmentPolicy(portfolioId, policyId, 1L, removal(), sc); break
      case "history": resource.getEnvironmentPolicyHistory(portfolioId, policyId,
        new EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHistoryHolder(), sc); break
    }
  }

  def "someone with access to an application in the portfolio, but not an admin, can list and read its policies, but can't #call"() {
    given:
      role(false, false, true)
    when:
      resource.listEnvironmentPolicies(portfolioId, new EnvironmentPolicyServiceDelegate.ListEnvironmentPoliciesHolder(), sc)
      resource.getEnvironmentPolicy(portfolioId, policyId, new EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHolder(), sc)
    then:
      1 * policyApi.list(portfolioId, false) >> []
      1 * policyApi.get(portfolioId, policyId, false) >> new EnvironmentPolicy()
    when:
      invoke(call)
    then:
      thrown(ForbiddenException)
      0 * policyApi.create(*_)
      0 * policyApi.update(*_)
      0 * policyApi.delete(*_)
      0 * policyApi.history(*_)
    where:
      call << ["create", "update", "delete", "history"]
  }

  def "someone who isn't an admin can't see which environments, of applications they may not see, have a policy"() {
    given:
      role(false, false, true)
      def list = new EnvironmentPolicyServiceDelegate.ListEnvironmentPoliciesHolder()
      list.includeEnvironments = true
      def get = new EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHolder()
      get.includeEnvironments = true
    when:
      resource.listEnvironmentPolicies(portfolioId, list, sc)
    then:
      thrown(ForbiddenException)
      0 * policyApi.list(*_)
    when:
      resource.getEnvironmentPolicy(portfolioId, policyId, get, sc)
    then:
      thrown(ForbiddenException)
      0 * policyApi.get(*_)
  }

  def "a #who can see which environments have a policy"() {
    given:
      role(superuser, portfolioAdmin, false)
      def list = new EnvironmentPolicyServiceDelegate.ListEnvironmentPoliciesHolder()
      list.includeEnvironments = true
      def get = new EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHolder()
      get.includeEnvironments = true
    when:
      resource.listEnvironmentPolicies(portfolioId, list, sc)
      resource.getEnvironmentPolicy(portfolioId, policyId, get, sc)
    then:
      1 * policyApi.list(portfolioId, true) >> []
      1 * policyApi.get(portfolioId, policyId, true) >> new EnvironmentPolicy()
    where:
      who                | superuser | portfolioAdmin
      "superuser"        | true      | false
      "portfolio admin"  | false     | true
  }

  def "who last changed a policy is shown to an admin, as its history is, but not to a reader (#who)"() {
    given:
      role(false, admin, true)
      def orm = new OptionalAnemicPerson().id(UUID.randomUUID()).name("Orm Kornaphat").email("orm@omu.example")
      policyApi.list(portfolioId, false) >> [new EnvironmentPolicy().name("isaan").whoUpdated(orm)]
      policyApi.get(portfolioId, policyId, false) >> new EnvironmentPolicy().name("isaan").whoUpdated(orm)
    when:
      def listed = resource.listEnvironmentPolicies(portfolioId, new EnvironmentPolicyServiceDelegate.ListEnvironmentPoliciesHolder(), sc)
      def read = resource.getEnvironmentPolicy(portfolioId, policyId, new EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHolder(), sc)
    then:
      listed.policies*.name == ["isaan"]
      [listed.policies[0].whoUpdated, read.whoUpdated]*.email == (admin ? ["orm@omu.example"] * 2 : [null, null])
      (read.whoUpdated != null) == admin
    where:
      who      | admin
      "admin"  | true
      "reader" | false
  }

  def "a policy's description can be 300 characters, not counting space around it, and no longer (#length)"() {
    given:
      role(true, false, false)
      def description = "  " + "k" * length + "  "
      def outcomes = []
    when:
      [{ resource.createEnvironmentPolicy(portfolioId, new CreateEnvironmentPolicy().name("isaan").description(description), sc) },
       { resource.updateEnvironmentPolicy(portfolioId, policyId, new UpdateEnvironmentPolicy().name("isaan").description(description).version(1), sc) }
      ].each { call ->
        try {
          call()
          outcomes.add("saved")
        } catch (BadRequestException e) {
          outcomes.add("refused")
        }
      }
    then:
      policyApi.create(*_) >> new EnvironmentPolicy()
      policyApi.update(*_) >> new EnvironmentPolicy()
      outcomes == [outcome, outcome]
    where:
      length | outcome
      300    | "saved"
      301    | "refused"
  }

  def "a replacement that isn't another of the portfolio's policies is a bad request"() {
    given:
      role(true, false, false)
      policyApi.delete(*_) >> { throw new EnvironmentPolicyApi.PolicyNotInPortfolioException() }
    when:
      resource.deleteEnvironmentPolicy(portfolioId, policyId, 1L, removal(UUID.randomUUID()), sc)
    then:
      thrown(BadRequestException)
  }

  def "removing the portfolio's original production policy is a bad request"() {
    given:
      role(true, false, false)
      policyApi.delete(*_) >> { throw new EnvironmentPolicyApi.ProductionPolicyCantBeRemovedException() }
    when:
      resource.deleteEnvironmentPolicy(portfolioId, policyId, 1L, removal(), sc)
    then:
      thrown(BadRequestException)
  }

  def "someone with no access to the portfolio can't list its policies"() {
    given:
      role(false, false, false)
    when:
      resource.listEnvironmentPolicies(portfolioId, new EnvironmentPolicyServiceDelegate.ListEnvironmentPoliciesHolder(), sc)
    then:
      thrown(ForbiddenException)
      0 * policyApi.list(*_)
  }

  def "a #who creates, changes and removes policies and reads their history, in their own name"() {
    given:
      role(superuser, portfolioAdmin, false)
      def replacementId = UUID.randomUUID()
      def create = new CreateEnvironmentPolicy().name("kwong pastry")
      def update = new UpdateEnvironmentPolicy().name("kwong pastry").version(2)
    when:
      resource.createEnvironmentPolicy(portfolioId, create, sc)
      resource.updateEnvironmentPolicy(portfolioId, policyId, update, sc)
      resource.deleteEnvironmentPolicy(portfolioId, policyId, 3L, removal(replacementId), sc)
      resource.getEnvironmentPolicyHistory(portfolioId, policyId, new EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHistoryHolder(), sc)
    then:
      1 * policyApi.create(portfolioId, create, ling) >> new EnvironmentPolicy()
      1 * policyApi.update(portfolioId, policyId, update, ling) >> new EnvironmentPolicy()
      1 * policyApi.delete(portfolioId, policyId, 3L, replacementId, ling)
      1 * policyApi.history(portfolioId, policyId, null, null) >> new EnvironmentPolicyHistoryResult()
    where:
      who                | superuser | portfolioAdmin
      "superuser"        | true      | false
      "portfolio admin"  | false     | true
  }

  def "the history of a policy in a portfolio that doesn't exist is not found"() {
    given:
      role(true, false, false)
    when:
      resource.getEnvironmentPolicyHistory(portfolioId, policyId, new EnvironmentPolicyServiceDelegate.GetEnvironmentPolicyHistoryHolder(), sc)
    then:
      1 * policyApi.history(portfolioId, policyId, null, null) >> null
      thrown(NotFoundException)
  }

  def "a policy with no name, or a name that is too long, is refused"() {
    given:
      role(true, false, false)
    when:
      resource.createEnvironmentPolicy(portfolioId, new CreateEnvironmentPolicy().name(name), sc)
    then:
      thrown(BadRequestException)
      0 * policyApi.create(*_)
    where:
      name << ["", "   ", "x" * 61]
  }

  def "a name already used in the portfolio is a conflict"() {
    given:
      role(true, false, false)
      policyApi.create(*_) >> { throw new EnvironmentPolicyApi.DuplicatePolicyNameException() }
    when:
      resource.createEnvironmentPolicy(portfolioId, new CreateEnvironmentPolicy().name("orm"), sc)
    then:
      def e = thrown(WebApplicationException)
      e.response.status == 409
  }
}
