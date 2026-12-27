package io.featurehub.mr.resources

import io.featurehub.db.api.CopyStrategiesApi
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CopiedStrategies
import io.featurehub.mr.model.CopyStrategies
import io.featurehub.mr.model.CopyStrategiesRefusal
import io.featurehub.mr.model.CopyStrategiesRefusalCode
import io.featurehub.mr.model.CopyStrategiesRefusalReason
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class CopyStrategiesResourceSpec extends Specification {
  AuthManagerService authManager = Mock()
  CopyStrategiesApi api = Mock()
  SecurityContext sc = Mock()
  UUID ling = UUID.randomUUID()
  UUID production = UUID.randomUUID()
  CopyStrategies copy = new CopyStrategies().fromEnvironmentId(UUID.randomUUID()).features([])
  CopyStrategiesResource resource = new CopyStrategiesResource(authManager, api)

  def setup() {
    authManager.who(sc) >> ling
  }

  def "it is copied as the person asking"() {
    given:
      def copied = new CopiedStrategies().features([]).groups([])
    when:
      def answer = resource.copyStrategies(production, copy, sc)
    then:
      1 * api.copy(production, copy, ling) >> copied
      answer.is(copied)
  }

  def "an environment they can't see is not found, and one they can't change is forbidden"() {
    when:
      resource.copyStrategies(production, copy, sc)
    then:
      1 * api.copy(production, copy, ling) >> null
      thrown(NotFoundException)
    when:
      resource.copyStrategies(production, copy, sc)
    then:
      1 * api.copy(production, copy, ling) >> { throw new CopyStrategiesApi.NotAllowed("orm can't change it") }
      thrown(ForbiddenException)
  }

  def "a refusal gives every reason, as a #status for #codes"() {
    given:
      def reasons = codes.collect { new CopyStrategiesRefusalReason().code(it).message("not now, orm") }
      api.copy(production, copy, ling) >> { throw new CopyStrategiesApi.Refused(reasons) }
    when:
      resource.copyStrategies(production, copy, sc)
    then:
      def e = thrown(WebApplicationException)
      e.response.status == status
      (e.response.entity as CopyStrategiesRefusal).reasons == reasons
    where:
      codes                                                                          || status
      [CopyStrategiesRefusalCode.LOCKED]                                             || 409
      [CopyStrategiesRefusalCode.CHANGED, CopyStrategiesRefusalCode.MISSING]         || 409
      [CopyStrategiesRefusalCode.INVALID]                                            || 400
      [CopyStrategiesRefusalCode.UNSAFE_REGEX]                                       || 400
      [CopyStrategiesRefusalCode.GROUP_INCOMPLETE]                                   || 400
      [CopyStrategiesRefusalCode.LOCKED, CopyStrategiesRefusalCode.PERCENTAGE_OVER_100] || 400
  }
}
