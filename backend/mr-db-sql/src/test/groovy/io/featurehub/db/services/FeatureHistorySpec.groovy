package io.featurehub.db.services

import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.RoleType
import org.apache.commons.lang3.RandomStringUtils

class FeatureHistorySpec extends Base3Spec {

  def "i an create a history of features and query it different ways"() {
    given: "i have multiple environments"
      def env2 = environmentSqlApi.create(new CreateEnvironment().description(RandomStringUtils.randomAlphabetic(10)).name(RandomStringUtils.randomAlphabetic(10)), app1.id, superPerson)
      def env3 = environmentSqlApi.create(new CreateEnvironment().description("env3").name(RandomStringUtils.randomAlphabetic(10)), app1.id, superPerson)
    and: "i have multiple features"
      List<DbApplicationFeature> features = []
      def c = { FeatureValueType type ->
        def feat = new CreateFeature().name(RandomStringUtils.randomAlphabetic(10)).key(RandomStringUtils.randomAlphabetic(10)).description("desc")
          .valueType(type)
        def f = applicationSqlApi.createApplicationLevelFeature(app1.id, feat, superPerson, Opts.empty())
        features.add(f)
      }
      3.times { c(FeatureValueType.BOOLEAN) }
      3.times { c(FeatureValueType.NUMBER) }
    and:
      def historyApi = new FeatureHistorySqlApi()
    when: "i ask for version history for all environments"
      def result = historyApi.listHistory(app1.id, [env1.id, env2.id, env3.id], [], [], [], null, null, false)
    then:
      // every feature, whatever its type, starts with a value (and so a history entry) in every environment
      result.max == 18
      result.items.size() == 18
      result.items.collect { it.envId }.unique().sort() == [env1.id, env2.id, env3.id].sort()
      result.items.collect { it.featureId }.unique().sort() == features.collect { it.id }.sort()
    when: "i update the second boolean it will return two versions"
      def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, features[1].key, Opts.empty())
      featureSqlApi.updateFeatureValueForEnvironment(env1.id, features[1].key, fv.value(true).locked(false), new PersonFeaturePermission(superPerson,
              [RoleType.CHANGE_VALUE, RoleType.UNLOCK] as Set<RoleType>))
      def result2 = historyApi.listHistory(app1.id, [env1.id], [], [], [features[1].id], null, null, false)
    then:
      result2.max == 2
      result2.items.size() == 1
      result2.items[0].history.size() == 2
      !result2.items[0].history[0].locked
      !result2.items[0].history[0].value
      !result2.items[0].history[1].locked
      result2.items[0].history[1].value
      result2.items[0].history[1].who.id == superPerson.id.id
      result2.items[0].history[1].who.name == superPerson.name
      result2.items[0].history[1].who.type == PersonType.PERSON
      result2.items[0].history[1].who.email == superPerson.email
    when: "i do the same query but reverse the order..."
      def result2Rev = historyApi.listHistory(app1.id, [env1.id], [], [], [features[1].id], null, null, true)
    then:
      result2Rev.max == 2
    when: "i update the first number and I see the version it started with and the new one"
      def num = featureSqlApi.getFeatureValueForEnvironment(env2.id, features[3].key, Opts.empty())
      featureSqlApi.updateFeatureValueForEnvironment(env2.id, features[3].key, num.value(45.32).locked(false), new PersonFeaturePermission(superPerson,
        [RoleType.CHANGE_VALUE, RoleType.UNLOCK] as Set<RoleType>))
      def result3 = historyApi.listHistory(app1.id, [env2.id], [], [features[3].key], [], null, null, false)
    then:
      result3.max == 2
      result3.items.size() == 1
      result3.items[0].history.size() == 2
      result3.items[0].history[0].value == null
      !result3.items[0].history[0].locked
      result3.items[0].history[1].value == 45.32
    when: "i use an app id that doesn't relate to the features"
      def result4 = historyApi.listHistory(UUID.randomUUID(), [env2.id], [], [features[3].key], [], null, null, false)
    then:
      result4.max == 0
      result4.items.size() == 0
  }

  def "across environments, newest first means by when it changed, not by each value's version"() {
    given: "a feature changed often in one environment, then once in another"
      def env2 = environmentSqlApi.create(new CreateEnvironment().description('isaan').name(RandomStringUtils.randomAlphabetic(10)), app1.id, superPerson)
      def feature = applicationSqlApi.createApplicationLevelFeature(app1.id, new CreateFeature()
        .name(RandomStringUtils.randomAlphabetic(10)).key('kwong_' + RandomStringUtils.randomAlphabetic(8)).valueType(FeatureValueType.BOOLEAN),
        superPerson, Opts.empty())
      def perms = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK] as Set<RoleType>)
      [true, false, true].each { value ->
        def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, feature.key, Opts.empty())
        featureSqlApi.updateFeatureValueForEnvironment(env1.id, feature.key, fv.value(value).locked(false), perms)
        Thread.sleep(5)
      }
      def other = featureSqlApi.getFeatureValueForEnvironment(env2.id, feature.key, Opts.empty())
      featureSqlApi.updateFeatureValueForEnvironment(env2.id, feature.key, other.value(true).locked(false), perms)
      def historyApi = new FeatureHistorySqlApi()
    when: "the newest change in any environment is asked for"
      def newest = historyApi.listHistory(app1.id, [], [], [feature.key], [], 1, null, true)
    then: "it is the one in the other environment, although its version (2) is lower than the first's (4)"
      newest.items.size() == 1
      newest.items[0].envId == env2.id
      newest.items[0].history*.version == [2L]
    when: "asked for oldest first, across both"
      def oldest = historyApi.listHistory(app1.id, [env1.id, env2.id], [], [feature.key], [], 100, null, false)
    then: "each environment's changes are still in version order"
      oldest.items.find { it.envId == env1.id }.history*.version == [1L, 2L, 3L, 4L]
      oldest.items.find { it.envId == env2.id }.history*.version == [1L, 2L]
  }

  def "within one environment, newest first across several features means by when each changed"() {
    given: "a feature changed often, then another changed once"
      def create = { String key ->
        applicationSqlApi.createApplicationLevelFeature(app1.id, new CreateFeature()
          .name(RandomStringUtils.randomAlphabetic(10)).key(key + RandomStringUtils.randomAlphabetic(8)).valueType(FeatureValueType.BOOLEAN),
          superPerson, Opts.empty())
      }
      def perms = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK] as Set<RoleType>)
      def change = { String key, boolean value ->
        def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
        featureSqlApi.updateFeatureValueForEnvironment(env1.id, key, fv.value(value).locked(false), perms)
        Thread.sleep(5)
      }
      def often = create('ling_')
      def once = create('orm_')
      [true, false, true].each { change(often.key, it) }
      change(once.key, true)
      def historyApi = new FeatureHistorySqlApi()
    when: "the newest change to either is asked for"
      def newest = historyApi.listHistory(app1.id, [env1.id], [], keys ? [often.key, once.key] : [], keys ? [] : [often.id, once.id], 1, null, true)
    then: "it is the second feature's, although its version (2) is lower than the first's (4)"
      newest.items*.featureId == [once.id]
      newest.items[0].history*.version == [2L]
    where:
      keys << [true, false]
  }
}
