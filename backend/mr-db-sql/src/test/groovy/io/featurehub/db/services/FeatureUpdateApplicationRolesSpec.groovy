package io.featurehub.db.services

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.Opts
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.model.DbPerson
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.model.Application
import io.featurehub.mr.model.ApplicationGroupRole
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.UpdateGroup

/**
 * Updating a feature across its environments uses the application roles held in that feature's application, and no
 * other. Being able to create or edit features also allows locking and unlocking, so that is what shows them here.
 */
class FeatureUpdateApplicationRolesSpec extends Base3Spec {
  FeatureSqlApi features
  Person ling
  Application otherApp
  String key

  def setup() {
    features = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi), updateFeatureApi)
    otherApp = applicationSqlApi.createApplication(portfolio.id, new CreateApplication().name(ranName()).description('isaan'), superPerson)

    def dbLing = new DbPerson.Builder().email("ling-${ranName()}@omu.co".toLowerCase()).name('Lingling Kwong').build()
    db.save(dbLing)
    ling = convertUtils.toPerson(dbLing)

    key = ranName()
    applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).key(key).valueType(FeatureValueType.STRING).description('kwong pastry'), superPerson, Opts.empty())

    lingsGroup { Group g ->
      groupSqlApi.updateGroup(g.id, new UpdateGroup().version(g.version).environmentRoles([
        new EnvironmentGroupRole().environmentId(env1.id).roles([RoleType.CHANGE_VALUE])]), app1.id, false, true, superuser, Opts.empty())
    }
  }

  void lingsGroup(Closure giveRoles) {
    def group = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()), superPerson)
    giveRoles(groupSqlApi.addPersonsToGroup(group.id, [ling.id.id], superuser, Opts.empty()))
  }

  void lingHas(ApplicationRoleType role, Application app) {
    lingsGroup { Group g ->
      groupSqlApi.updateGroup(g.id, new UpdateGroup().version(g.version).applicationRoles([
        new ApplicationGroupRole().applicationId(app.id).groupId(g.id).roles([role])]), app.id, true, false, superuser, Opts.empty())
    }
  }

  void valueExists(boolean locked) {
    features.createFeatureValueForEnvironment(env1.id, key, new FeatureValue().key(key).locked(locked).valueString('tofu'),
      new PersonFeaturePermission(superPerson, RoleType.values().toList().toSet()))
  }

  FeatureValue stored() {
    return features.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
  }

  void updateAsLing(FeatureValue fv) {
    features.updateAllFeatureValuesByApplicationForKey(app1.id, key, [fv.environmentId(env1.id)], ling, Opts.empty())
  }

  def "with #role in another application of the portfolio, a value that is locked=#locked cannot be locked or unlocked"() {
    given:
      valueExists(locked)
      lingHas(role, otherApp)
    when:
      updateAsLing(stored().locked(!locked))
    then:
      thrown(FeatureApi.NoAppropriateRole)
      stored().locked == locked
    where:
      role                               | locked
      ApplicationRoleType.FEATURE_CREATE | false
      ApplicationRoleType.FEATURE_CREATE | true
      ApplicationRoleType.FEATURE_EDIT   | false
      ApplicationRoleType.FEATURE_EDIT   | true
  }

  def "a feature's first value cannot be locked with a role from another application"() {
    given:
      lingHas(ApplicationRoleType.FEATURE_CREATE, otherApp)
    when:
      updateAsLing(new FeatureValue().key(key).locked(true).valueString('char-siu'))
    then: "the value stays as the feature started"
      thrown(FeatureApi.NoAppropriateRole)
      with(stored()) { !locked && valueString == null && version == 1 }
  }

  def "with #role in the feature's own application, a value that is locked=#locked can be locked or unlocked"() {
    given: "a role in the other application too makes no difference"
      valueExists(locked)
      lingHas(role, app1)
      lingHas(ApplicationRoleType.APP_STRATEGY_CREATE, otherApp)
    when:
      updateAsLing(stored().locked(!locked))
    then:
      stored().locked == !locked
    where:
      role                               | locked
      ApplicationRoleType.FEATURE_CREATE | false
      ApplicationRoleType.FEATURE_CREATE | true
      ApplicationRoleType.FEATURE_EDIT   | false
      ApplicationRoleType.FEATURE_EDIT   | true
  }

  def "a role in another application doesn't affect what the environment role allows"() {
    given:
      valueExists(false)
      lingHas(ApplicationRoleType.FEATURE_CREATE, otherApp)
    when:
      updateAsLing(stored().value('fiona'))
    then:
      stored().valueString == 'fiona'
  }

  def "the first value of a non-boolean feature in an environment has its strategies checked, as every later one does"() {
    when: "a string feature's first value has a regular expression that can take exponential time"
      features.createFeatureValueForEnvironment(env1.id, key, new FeatureValue().key(key).locked(false).valueString('tofu')
        .rolloutStrategies([new RolloutStrategy().name('khon kaen').value('juad').attributes([
          new RolloutStrategyAttribute().id('ling').type(RolloutStrategyFieldType.STRING).fieldName('city')
            .conditional(RolloutStrategyAttributeConditional.REGEX).values(['^(a+)+$'])])]),
        new PersonFeaturePermission(superPerson, RoleType.values().toList().toSet()))
    then:
      thrown(RolloutStrategyValidator.InvalidStrategyCombination)
      with(stored()) { valueString == null && !rolloutStrategies && version == 1 }
  }
}
