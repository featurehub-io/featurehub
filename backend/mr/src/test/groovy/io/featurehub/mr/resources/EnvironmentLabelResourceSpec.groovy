package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.EnvironmentLabelApi
import io.featurehub.mr.api.EnvironmentLabelServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CreateEnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabelHistoryResult
import io.featurehub.mr.model.OptionalAnemicPerson
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.UpdateEnvironmentLabel
import io.featurehub.mr.utils.PortfolioFeaturePermissionUtils
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * Only portfolio admins and superusers change a portfolio's environment labels or read their history. Anyone with
 * access to an application in the portfolio can list them.
 */
class EnvironmentLabelResourceSpec extends Specification {
  AuthManagerService authManager
  ApplicationApi applicationApi
  EnvironmentLabelApi labelApi
  EnvironmentLabelResource resource
  SecurityContext sc
  Person ling
  UUID portfolioId
  UUID labelId

  def setup() {
    authManager = Mock()
    applicationApi = Mock()
    labelApi = Mock()
    sc = Mock()
    ling = new Person().id(new PersonId().id(UUID.randomUUID())).name("lingling kwong")
    portfolioId = UUID.randomUUID()
    labelId = UUID.randomUUID()
    authManager.from(sc) >> ling
    resource = new EnvironmentLabelResource(authManager, labelApi, new PortfolioFeaturePermissionUtils(authManager, applicationApi))
  }

  void role(boolean superuser, boolean portfolioAdmin, boolean reader) {
    authManager.isOrgAdmin(ling) >> superuser
    authManager.isPortfolioAdmin(portfolioId, ling) >> portfolioAdmin
    applicationApi.personIsFeatureReaderInPortfolio(portfolioId, ling.id.id) >> reader
    applicationApi.personIsFeatureCreatorInPortfolio(portfolioId, ling.id.id) >> reader
  }

  void invoke(String call) {
    switch (call) {
      case "create": resource.createEnvironmentLabel(portfolioId, new CreateEnvironmentLabel().name("isaan"), sc); break
      case "update": resource.updateEnvironmentLabel(portfolioId, labelId, new UpdateEnvironmentLabel().name("isaan").version(1), sc); break
      case "delete": resource.deleteEnvironmentLabel(portfolioId, labelId, 1L, sc); break
      case "history": resource.getEnvironmentLabelHistory(portfolioId, labelId,
        new EnvironmentLabelServiceDelegate.GetEnvironmentLabelHistoryHolder(), sc); break
    }
  }

  def "someone with access to an application in the portfolio, but not an admin, can list and read its labels, but can't #call"() {
    given:
      role(false, false, true)
    when:
      resource.listEnvironmentLabels(portfolioId, new EnvironmentLabelServiceDelegate.ListEnvironmentLabelsHolder(), sc)
      resource.getEnvironmentLabel(portfolioId, labelId, new EnvironmentLabelServiceDelegate.GetEnvironmentLabelHolder(), sc)
    then:
      1 * labelApi.list(portfolioId, false) >> []
      1 * labelApi.get(portfolioId, labelId, false) >> new EnvironmentLabel()
    when:
      invoke(call)
    then:
      thrown(ForbiddenException)
      0 * labelApi.create(*_)
      0 * labelApi.update(*_)
      0 * labelApi.delete(*_)
      0 * labelApi.history(*_)
    where:
      call << ["create", "update", "delete", "history"]
  }

  def "someone who isn't an admin can't see which environments, of applications they may not see, have a label"() {
    given:
      role(false, false, true)
      def list = new EnvironmentLabelServiceDelegate.ListEnvironmentLabelsHolder()
      list.includeEnvironments = true
      def get = new EnvironmentLabelServiceDelegate.GetEnvironmentLabelHolder()
      get.includeEnvironments = true
    when:
      resource.listEnvironmentLabels(portfolioId, list, sc)
    then:
      thrown(ForbiddenException)
      0 * labelApi.list(*_)
    when:
      resource.getEnvironmentLabel(portfolioId, labelId, get, sc)
    then:
      thrown(ForbiddenException)
      0 * labelApi.get(*_)
  }

  def "a #who can see which environments have a label"() {
    given:
      role(superuser, portfolioAdmin, false)
      def list = new EnvironmentLabelServiceDelegate.ListEnvironmentLabelsHolder()
      list.includeEnvironments = true
      def get = new EnvironmentLabelServiceDelegate.GetEnvironmentLabelHolder()
      get.includeEnvironments = true
    when:
      resource.listEnvironmentLabels(portfolioId, list, sc)
      resource.getEnvironmentLabel(portfolioId, labelId, get, sc)
    then:
      1 * labelApi.list(portfolioId, true) >> []
      1 * labelApi.get(portfolioId, labelId, true) >> new EnvironmentLabel()
    where:
      who                | superuser | portfolioAdmin
      "superuser"        | true      | false
      "portfolio admin"  | false     | true
  }

  def "who last changed a label is shown to an admin, as its history is, but not to a reader (#who)"() {
    given:
      role(false, admin, true)
      def orm = new OptionalAnemicPerson().id(UUID.randomUUID()).name("Orm Kornaphat").email("orm@omu.example")
      labelApi.list(portfolioId, false) >> [new EnvironmentLabel().name("isaan").whoUpdated(orm)]
      labelApi.get(portfolioId, labelId, false) >> new EnvironmentLabel().name("isaan").whoUpdated(orm)
    when:
      def listed = resource.listEnvironmentLabels(portfolioId, new EnvironmentLabelServiceDelegate.ListEnvironmentLabelsHolder(), sc)
      def read = resource.getEnvironmentLabel(portfolioId, labelId, new EnvironmentLabelServiceDelegate.GetEnvironmentLabelHolder(), sc)
    then:
      listed.labels*.name == ["isaan"]
      [listed.labels[0].whoUpdated, read.whoUpdated]*.email == (admin ? ["orm@omu.example"] * 2 : [null, null])
      (read.whoUpdated != null) == admin
    where:
      who      | admin
      "admin"  | true
      "reader" | false
  }

  def "a label's description can be 300 characters, not counting space around it, and no longer (#length)"() {
    given:
      role(true, false, false)
      def description = "  " + "k" * length + "  "
      def outcomes = []
    when:
      [{ resource.createEnvironmentLabel(portfolioId, new CreateEnvironmentLabel().name("isaan").description(description), sc) },
       { resource.updateEnvironmentLabel(portfolioId, labelId, new UpdateEnvironmentLabel().name("isaan").description(description).version(1), sc) }
      ].each { call ->
        try {
          call()
          outcomes.add("saved")
        } catch (BadRequestException e) {
          outcomes.add("refused")
        }
      }
    then:
      labelApi.create(*_) >> new EnvironmentLabel()
      labelApi.update(*_) >> new EnvironmentLabel()
      outcomes == [outcome, outcome]
    where:
      length | outcome
      300    | "saved"
      301    | "refused"
  }

  def "turning off shown as production on the portfolio's production label is a bad request"() {
    given:
      role(true, false, false)
      labelApi.update(*_) >> { throw new EnvironmentLabelApi.ProductionLabelMustBeShownAsProductionException() }
    when:
      resource.updateEnvironmentLabel(portfolioId, labelId, new UpdateEnvironmentLabel().name("production").version(1), sc)
    then:
      thrown(BadRequestException)
  }

  def "removing the portfolio's production label is a bad request"() {
    given:
      role(true, false, false)
      labelApi.delete(*_) >> { throw new EnvironmentLabelApi.ProductionLabelCantBeRemovedException() }
    when:
      resource.deleteEnvironmentLabel(portfolioId, labelId, 1L, sc)
    then:
      thrown(BadRequestException)
  }

  def "someone with no access to the portfolio can't list its labels"() {
    given:
      role(false, false, false)
    when:
      resource.listEnvironmentLabels(portfolioId, new EnvironmentLabelServiceDelegate.ListEnvironmentLabelsHolder(), sc)
    then:
      thrown(ForbiddenException)
      0 * labelApi.list(*_)
  }

  def "a #who creates, changes and removes labels and reads their history, in their own name"() {
    given:
      role(superuser, portfolioAdmin, false)
      def create = new CreateEnvironmentLabel().name("kwong pastry")
      def update = new UpdateEnvironmentLabel().name("kwong pastry").version(2)
    when:
      resource.createEnvironmentLabel(portfolioId, create, sc)
      resource.updateEnvironmentLabel(portfolioId, labelId, update, sc)
      resource.deleteEnvironmentLabel(portfolioId, labelId, 3L, sc)
      resource.getEnvironmentLabelHistory(portfolioId, labelId, new EnvironmentLabelServiceDelegate.GetEnvironmentLabelHistoryHolder(), sc)
    then:
      1 * labelApi.create(portfolioId, create, ling) >> new EnvironmentLabel()
      1 * labelApi.update(portfolioId, labelId, update, ling) >> new EnvironmentLabel()
      1 * labelApi.delete(portfolioId, labelId, 3L, ling)
      1 * labelApi.history(portfolioId, labelId, null, null) >> new EnvironmentLabelHistoryResult()
    where:
      who                | superuser | portfolioAdmin
      "superuser"        | true      | false
      "portfolio admin"  | false     | true
  }

  def "the history of a label in a portfolio that doesn't exist is not found"() {
    given:
      role(true, false, false)
    when:
      resource.getEnvironmentLabelHistory(portfolioId, labelId, new EnvironmentLabelServiceDelegate.GetEnvironmentLabelHistoryHolder(), sc)
    then:
      1 * labelApi.history(portfolioId, labelId, null, null) >> null
      thrown(NotFoundException)
  }

  def "a label with no name, or a name that is too long, is refused"() {
    given:
      role(true, false, false)
    when:
      resource.createEnvironmentLabel(portfolioId, new CreateEnvironmentLabel().name(name), sc)
    then:
      thrown(BadRequestException)
      0 * labelApi.create(*_)
    where:
      name << ["", "   ", "x" * 61]
  }

  def "a name already used in the portfolio is a conflict"() {
    given:
      role(true, false, false)
      labelApi.create(*_) >> { throw new EnvironmentLabelApi.DuplicateLabelNameException() }
    when:
      resource.createEnvironmentLabel(portfolioId, new CreateEnvironmentLabel().name("orm"), sc)
    then:
      def e = thrown(WebApplicationException)
      e.response.status == 409
  }
}
