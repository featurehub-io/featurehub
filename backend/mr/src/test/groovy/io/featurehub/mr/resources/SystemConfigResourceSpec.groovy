package io.featurehub.mr.resources

import io.featurehub.db.api.SystemConfigApi
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.UpdatedSystemConfig
import io.featurehub.mr.model.UpdatedSystemConfigs
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class SystemConfigResourceSpec extends Specification {
  SystemConfigApi api = Mock()
  AuthManagerService auth = Mock()
  SystemConfigResource resource

  def setup() {
    // system config is on unless system-config.enabled says otherwise
    resource = new SystemConfigResource(api, auth)
    def ling = new Person().id(new PersonId().id(UUID.randomUUID()))
    auth.from(_) >> ling
    auth.isOrgAdmin(ling) >> true
  }

  def "a refused change is a 400 that says why, so the Admin UI can tell the person"() {
    given:
      api.updateConfigs(_, _, false) >> {
        throw new SystemConfigApi.UpdateSystemConfigFailedException(
          'Configuration `scim.seat-cap` has been changed elsewhere, please refresh and try again')
      }
    when:
      resource.createOrUpdateSystemConfigs(new UpdatedSystemConfigs().configs(
        [new UpdatedSystemConfig().key('scim.seat-cap').version(1).value(60)]), Mock(SecurityContext))
    then:
      def e = thrown(BadRequestException)
      e.response.status == 400
      e.response.entity == 'Configuration `scim.seat-cap` has been changed elsewhere, please refresh and try again'
  }
}
