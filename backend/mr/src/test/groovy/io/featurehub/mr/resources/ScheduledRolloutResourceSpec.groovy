package io.featurehub.mr.resources

import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.ScheduledRolloutApi
import io.featurehub.db.api.ScheduledRolloutTickNowApi
import io.featurehub.db.services.Conversions
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.api.ScheduledRolloutServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CopyScheduledRollout
import io.featurehub.mr.model.CreateScheduledRollout
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PortfolioGroupRoleType
import io.featurehub.mr.model.PullScheduledRollout
import io.featurehub.mr.model.ScheduledRollout
import io.featurehub.mr.model.ScheduledRolloutLinks
import io.featurehub.mr.model.ScheduledRolloutPullPreview
import io.featurehub.mr.model.SkipScheduledRolloutPull
import io.featurehub.mr.model.ScheduledRolloutCopyPreview
import io.featurehub.mr.model.ScheduledRolloutCopyTo
import io.featurehub.mr.model.ScheduledRolloutOwner
import io.featurehub.mr.model.ScheduledRolloutOwnerCheck
import io.featurehub.mr.model.ScheduledRolloutPeople
import io.featurehub.mr.model.ScheduledRolloutRefusal
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutStepBackTo
import io.featurehub.mr.model.ScheduledRolloutVersion
import io.featurehub.mr.model.ScheduledRolloutsAffected
import io.featurehub.mr.utils.ApplicationUtils
import io.featurehub.mr.utils.PortfolioAuthUtilsImpl
import jakarta.persistence.OptimisticLockException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class ScheduledRolloutResourceSpec extends Specification {
  AuthManagerService authManager = Mock()
  ScheduledRolloutApi api = Mock()
  ScheduledRolloutTickNowApi tickNow = Mock()
  GroupApi groupApi = Mock()
  SecurityContext sc = Mock()
  UUID ling = UUID.randomUUID()
  UUID id = UUID.randomUUID()
  ApplicationApi applicationApi = Mock()
  Conversions conversions = Mock()
  // the real ones, as what they allow is what matters
  ScheduledRolloutResource resource = new ScheduledRolloutResource(authManager, api, groupApi,
    new ApplicationUtils(authManager, applicationApi), new PortfolioAuthUtilsImpl(authManager, conversions, groupApi))

  def setup() {
    authManager.who(sc) >> ling
    authManager.from(sc) >> new Person().id(new PersonId().id(ling))
  }

  static ScheduledRolloutRefusalReason reason(ScheduledRolloutRefusalCode code) {
    new ScheduledRolloutRefusalReason().code(code).message("not now, orm")
  }

  def "what is asked is asked as the person asking"() {
    given:
      def rollout = new ScheduledRollout().id(id)
    when:
      def enabled = resource.enableScheduledRollout(id, new ScheduledRolloutVersion().version(4), sc)
    then:
      1 * api.enable(id, 4L, ling) >> rollout
      0 * api._
      enabled.is(rollout)
  }

  def "one they can't see is not found, and one they can but may not change is forbidden"() {
    when:
      resource.getScheduledRollout(id, sc)
    then:
      1 * api.get(id, ling) >> null
      thrown(NotFoundException)
    when:
      resource.cancelScheduledRollout(id, sc)
    then:
      1 * api.cancel(id, ling) >> { throw new ScheduledRolloutApi.NotAllowed("only its editors can") }
      thrown(ForbiddenException)
  }

  def "a new owner is checked as the person asking"() {
    given:
      def orm = UUID.randomUUID()
      def check = new ScheduledRolloutOwnerCheck().willPause(false)
    when:
      def answer = resource.checkScheduledRolloutOwner(id, new ScheduledRolloutOwner().personId(orm), sc)
    then:
      1 * api.checkOwner(id, orm, ling) >> check
      answer.is(check)
  }

  def "a copy is looked at and made as the person asking"() {
    given:
      def isaan = UUID.randomUUID()
      def preview = new ScheduledRolloutCopyPreview().revision(3)
      def wanted = new CopyScheduledRollout().environmentId(isaan).revision(3).name("Keep Silent")
      def copied = new ScheduledRollout().id(UUID.randomUUID())
    when:
      def seen = resource.previewScheduledRolloutCopy(id, new ScheduledRolloutCopyTo().environmentId(isaan), sc)
      def made = resource.copyScheduledRollout(id, wanted, sc)
    then:
      1 * api.previewCopy(id, isaan, ling) >> preview
      1 * api.copy(id, wanted, ling) >> copied
      seen.is(preview)
      made.is(copied)
  }

  def "changes are looked at, pulled, skipped and unlinked as the person asking"() {
    given:
      def links = new ScheduledRolloutLinks().copies([])
      def preview = new ScheduledRolloutPullPreview().version(2).upstreamRevision(3)
      def wanted = new PullScheduledRollout().version(2).upstreamRevision(3)
      def (pulled, skipped, unlinked) = (1..3).collect { new ScheduledRollout().id(UUID.randomUUID()) }
    when:
      def seen = [resource.getScheduledRolloutLinks(id, sc), resource.previewScheduledRolloutPull(id, sc),
                  resource.pullScheduledRollout(id, wanted, sc),
                  resource.skipScheduledRolloutPull(id, new SkipScheduledRolloutPull().upstreamRevision(3), sc),
                  resource.unlinkScheduledRollout(id, sc)]
    then:
      1 * api.links(id, ling) >> links
      1 * api.previewPull(id, ling) >> preview
      1 * api.pull(id, wanted, ling) >> pulled
      1 * api.skipPull(id, 3, ling) >> skipped
      1 * api.unlink(id, ling) >> unlinked
      seen == [links, preview, pulled, skipped, unlinked]
  }

  def "someone finds everyone only if they may search for people: admin #admin, group member manager #manager"() {
    given:
      def people = new ScheduledRolloutPeople()
      authManager.isAnyAdmin(ling) >> admin
      groupApi.isGroupMemberManagerInAnyPortfolio(ling) >> manager
    when:
      def answer = resource.findScheduledRolloutPeople(id, new ScheduledRolloutServiceDelegate.FindScheduledRolloutPeopleHolder(filter: "orm", without: [ling]), sc)
    then:
      1 * api.people(id, "orm", everyone, [ling], ling) >> people
      answer.is(people)
    where:
      admin | manager || everyone
      false | false   || false
      true  | false   || true
      false | true    || true
  }

  def "whoever can delete an application strategy is told whether that affects scheduled rollouts: #affected"() {
    given:
      def (UUID app, UUID uni) = [UUID.randomUUID(), UUID.randomUUID()]
    when:
      def answer = resource.applicationStrategyScheduledRollouts(app, uni, sc)
    then:
      applicationApi.personApplicationRoles(app, ling) >> ([ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE] as Set)
      1 * api.deletingApplicationStrategyAffects(app, uni) >> affected
      answer == new ScheduledRolloutsAffected().affected(affected)
    where:
      affected << [true, false]
  }

  def "nobody else is told of an application strategy's, whatever they can do: #roles"() {
    given: "they can delete another application's"
      def app = UUID.randomUUID()
      applicationApi.personApplicationRoles(_, ling) >> { UUID asked, UUID who ->
        (asked == app ? roles : [ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE]) as Set }
      applicationApi.personIsFeatureReader(_, _) >> true
    when:
      resource.applicationStrategyScheduledRollouts(app, UUID.randomUUID(), sc)
    then:
      thrown(ForbiddenException)
      0 * api._
    where:
      roles << [[], [ApplicationRoleType.APP_STRATEGY_EDIT, ApplicationRoleType.APP_STRATEGY_CREATE,
                     ApplicationRoleType.FEATURE_EDIT_AND_DELETE]]
  }

  def "whoever can delete a portfolio strategy is told whether that affects scheduled rollouts: #who"() {
    given:
      def (UUID portfolio, UUID chago) = [UUID.randomUUID(), UUID.randomUUID()]
      conversions.personIsSuperAdmin(ling) >> (who == "superuser")
      conversions.isPersonMemberOfPortfolioAdminGroup(portfolio, ling) >> (who == "portfolio admin")
      groupApi.portfolioRoles(ling, portfolio) >> (who == "group" ? [PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT_AND_DELETE] as Set : [] as Set)
    when:
      def answer = resource.portfolioStrategyScheduledRollouts(portfolio, chago, sc)
    then:
      1 * api.deletingPortfolioStrategyAffects(portfolio, chago) >> true
      answer == new ScheduledRolloutsAffected().affected(true)
    where:
      who << ["superuser", "portfolio admin", "group"]
  }

  def "nobody else is told of a portfolio strategy's, whatever they can do: #roles"() {
    given: "they can delete another portfolio's"
      def portfolio = UUID.randomUUID()
      conversions.isPersonMemberOfPortfolioAdminGroup(_, ling) >> { UUID asked, UUID who -> asked != portfolio }
      groupApi.portfolioRoles(ling, portfolio) >> (roles as Set)
      groupApi.isPersonMemberOfAnyPortfolioGroup(_, _) >> true
    when:
      resource.portfolioStrategyScheduledRollouts(portfolio, UUID.randomUUID(), sc)
    then:
      thrown(ForbiddenException)
      0 * api._
    where:
      roles << [[], [PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT, PortfolioGroupRoleType.GROUP_MEMBER_MANAGER]]
  }

  def "a strategy that isn't the application's or the portfolio's is not found, as when it is deleted"() {
    given:
      applicationApi.personApplicationRoles(_, _) >> ([ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE] as Set)
      conversions.personIsSuperAdmin(ling) >> true
      api.deletingApplicationStrategyAffects(_, _) >> null
      api.deletingPortfolioStrategyAffects(_, _) >> null
    when:
      resource.applicationStrategyScheduledRollouts(id, UUID.randomUUID(), sc)
    then:
      thrown(NotFoundException)
    when:
      resource.portfolioStrategyScheduledRollouts(id, UUID.randomUUID(), sc)
    then:
      thrown(NotFoundException)
  }

  def "a refusal says why, as a #status: #codes"() {
    when:
      resource.enableScheduledRollout(id, new ScheduledRolloutVersion().version(1), sc)
    then:
      1 * api.enable(_, _, _) >> { throw new ScheduledRolloutApi.Refused(codes.collect { reason(it) }) }
      def e = thrown(WebApplicationException)
      e.response.status == status
      e.response.mediaType == MediaType.APPLICATION_JSON_TYPE
      (e.response.entity as ScheduledRolloutRefusal).reasons*.code == codes
    where:
      codes                                                                          || status
      [ScheduledRolloutRefusalCode.INVALID]                                          || 400
      [ScheduledRolloutRefusalCode.LIMIT, ScheduledRolloutRefusalCode.POINT_IN_PAST] || 400
      [ScheduledRolloutRefusalCode.OVERLAP, ScheduledRolloutRefusalCode.LOCKED]      || 409
      [ScheduledRolloutRefusalCode.VERSION]                                          || 409
  }

  def "someone else changing it at the same time is a conflict"() {
    when:
      resource.pauseScheduledRollout(id, sc)
    then:
      1 * api.pause(id, ling) >> { throw new OptimisticLockException() }
      def e = thrown(WebApplicationException)
      e.response.status == 409
      (e.response.entity as ScheduledRolloutRefusal).reasons*.code == [ScheduledRolloutRefusalCode.VERSION]
  }

  def "going back to before the first point is asked for with no time"() {
    when:
      resource.previewScheduledRolloutStepBack(id, new ScheduledRolloutStepBackTo(), sc)
    then:
      1 * api.previewStepBack(id, null, ling) >> null
      thrown(NotFoundException)
  }

  def "a change to no value and one that leaves the value alone are told apart in what is sent"() {
    given:
      ObjectMapper mapper = CacheJsonMapper.mapper
      def step = { String change ->
        mapper.readValue("""{"name": "isaan ramp", "timeZone": "Asia/Bangkok", "featureValues": [{"featureValueId": "${id}",
          "targets": [{"type": "FV_DEFAULT", "steps": [{"at": "2026-12-31T10:00:00Z" $change}]}]}]}""".toString(),
          CreateScheduledRollout).featureValues[0].targets[0].steps[0]
      }
    expect:
      step(', "value": {"set": null}').value != null
      step(', "value": {"set": null}').value.set == null
      step(', "value": {"set": "tofu"}').value.set == "tofu"
      step(', "percentage": {"set": 200000}').value == null
      step('').percentage == null
  }

  def "a superuser can run the next point now, which nobody else can"() {
    given:
      authManager.isOrgAdmin(_) >> superuser
    when:
      def status = null
      try {
        status = new ScheduledRolloutTickNowResource(authManager, tickNow).tickNow(id, sc).status
      } catch (ForbiddenException ignored) {
        status = 403
      }
    then:
      (superuser ? 1 : 0) * tickNow.tickNow(id) >> ran
      status == expected
    where:
      superuser | ran   || expected
      true      | true  || 204
      true      | false || 409
      false     | true  || 403
  }

  def "it isn't there unless the server is told to have it"() {
    given:
      if (property != null) System.setProperty(ScheduledRolloutTickNowResource.PROPERTY, property)
    expect:
      ScheduledRolloutTickNowResource.@Companion.enabled == there
    cleanup:
      System.clearProperty(ScheduledRolloutTickNowResource.PROPERTY)
    where:
      property | there
      null     | false
      "false"  | false
      "true"   | true
  }
}
