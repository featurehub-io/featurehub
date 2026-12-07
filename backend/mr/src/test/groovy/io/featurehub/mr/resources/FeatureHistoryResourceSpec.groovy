package io.featurehub.mr.resources

import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.FeatureHistoryApi
import io.featurehub.mr.api.FeatureHistoryServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.FeatureHistoryList
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * Feature history only covers the environments the caller can see. Asking only for environments they can't see
 * must give nothing, not the history of every environment in the application.
 */
class FeatureHistoryResourceSpec extends Specification {
  AuthManagerService authManager
  FeatureHistoryApi historyApi
  EnvironmentApi environmentApi
  FeatureHistoryResource resource
  SecurityContext ctx
  UUID appId = UUID.randomUUID()
  UUID permitted = UUID.randomUUID()
  UUID restricted = UUID.randomUUID()
  Person person = new Person().id(new PersonId().id(UUID.randomUUID())).name("lingling kwong")

  def setup() {
    authManager = Mock()
    historyApi = Mock()
    environmentApi = Mock()
    ctx = Mock()
    authManager.from(ctx) >> person
    resource = new FeatureHistoryResource(authManager, historyApi, environmentApi)
  }

  FeatureHistoryServiceDelegate.ListFeatureHistoryHolder asking(List<UUID> envIds) {
    def holder = new FeatureHistoryServiceDelegate.ListFeatureHistoryHolder()
    holder.environmentIds = envIds
    return holder
  }

  def "asking only for environments the caller can't see gives no history"() {
    given:
      environmentApi.getEnvironmentsUserCanAccess(appId, person.id.id) >> [permitted]
    when:
      def result = resource.listFeatureHistory(appId, asking([restricted]), ctx)
    then:
      result.items.isEmpty()
      result.max == 0
      0 * historyApi.listHistory(*_)
  }

  def "asking for a mix gives only the environments the caller can see"() {
    given:
      environmentApi.getEnvironmentsUserCanAccess(appId, person.id.id) >> [permitted]
    when:
      resource.listFeatureHistory(appId, asking([restricted, permitted]), ctx)
    then:
      1 * historyApi.listHistory(appId, [permitted], _, _, _, _, _, _) >> new FeatureHistoryList()
  }

  def "asking for no environments gives the ones the caller can see"() {
    given:
      environmentApi.getEnvironmentsUserCanAccess(appId, person.id.id) >> [permitted]
    when:
      resource.listFeatureHistory(appId, asking(null), ctx)
    then:
      1 * historyApi.listHistory(appId, [permitted], _, _, _, _, _, _) >> new FeatureHistoryList()
  }

  def "a caller who can see every environment gets the ones they ask for"() {
    given:
      environmentApi.getEnvironmentsUserCanAccess(appId, person.id.id) >> []
    when:
      resource.listFeatureHistory(appId, asking([restricted]), ctx)
    then:
      1 * historyApi.listHistory(appId, [restricted], _, _, _, _, _, _) >> new FeatureHistoryList()
  }

  def "a caller who can see no environments is refused"() {
    given:
      environmentApi.getEnvironmentsUserCanAccess(appId, person.id.id) >> null
    when:
      resource.listFeatureHistory(appId, asking([permitted]), ctx)
    then:
      thrown(NotFoundException)
  }
}
