package io.featurehub.db.services

import cd.connect.app.config.ThreadLocalConfigurationSource
import io.featurehub.db.api.Opts
import org.apache.commons.lang3.RandomStringUtils
import io.featurehub.mr.model.ServiceAccountPermission
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.listener.FeatureUpdateBySDKApi
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.Application
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.CreateServiceAccount
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy

class FeatureAuditingSpec extends Base2Spec {
  PortfolioSqlApi portfolioSqlApi
  Portfolio p1
  ApplicationSqlApi applicationSqlApi
  Application app
  CacheSource cacheSource
//  Feature feature
  FeatureSqlApi featureSqlApi
  EnvironmentSqlApi environmentSqlApi
  Environment env
  RolloutStrategyValidator rsValidator
  PersonFeaturePermission perms
  FeatureMessagingPublisher featureMessagingCloudEventPublisher
  ServiceAccountSqlApi serviceAccountApi
  InternalPersonApi internalPersonApi
  InternalFeatureApi internalFeatureApi
  UpdateFeatureApiImpl updateFeatureApi
  FeatureUpdateBySDKApi testSdkApi

  static UUID portfolioId = UUID.fromString('16364b24-b4ef-4052-9c33-5eb66b0d1baf')
//  static UUID

  def setup() {
    perms = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK] as Set<RoleType>)
    cacheSource = Mock()
    rsValidator = Mock()
    internalPersonApi = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi)
    rsValidator.validateStrategies(_, _, _) >> new RolloutStrategyValidator.ValidationFailure()
    rsValidator.validateStrategies(_, _, _, _, _) >> new RolloutStrategyValidator.ValidationFailure()
    rsValidator.validateStrategies(_, _, _, _) >> new RolloutStrategyValidator.ValidationFailure()
    ThreadLocalConfigurationSource.createContext(['auditing.enable': 'true'])
    featureMessagingCloudEventPublisher = Mock()

    serviceAccountApi = new ServiceAccountSqlApi(convertUtils, cacheSource, archiveStrategy, internalPersonApi)

    updateFeatureApi = new UpdateFeatureApiImpl(convertUtils, cacheSource, featureMessagingCloudEventPublisher)
    featureSqlApi = new FeatureSqlApi(convertUtils, rsValidator, Mock(CacheSourceFeatureGroupApi), updateFeatureApi)
    testSdkApi = new TestSDKFeatureUpdateServiceImpl(updateFeatureApi)

    portfolioSqlApi = new PortfolioSqlApi(db, convertUtils, archiveStrategy)
    p1 = portfolioSqlApi.getPortfolio("basic")

    if (p1 == null) {
      p1 = portfolioSqlApi.createPortfolio(new CreatePortfolio().name("basic").description("basic"), Opts.empty(), superuser)
    }

    internalFeatureApi = new InternalFeatureSqlApi(convertUtils, cacheSource, featureMessagingCloudEventPublisher)

    applicationSqlApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, internalFeatureApi)
    app = applicationSqlApi.getApplication(p1.id, "app1")

    if (app == null) {
      app = applicationSqlApi.createApplication(p1.id, new CreateApplication().name("app1").description("desc1"), superPerson)
    }

    db.currentTransaction().commit()

    environmentSqlApi = new EnvironmentSqlApi(db, convertUtils, cacheSource, archiveStrategy, internalFeatureApi, Mock(WebhookEncryptionService))
    env = environmentSqlApi.getEnvironment(app.id, "dev")

    if (env == null) {
      env = environmentSqlApi.create(new CreateEnvironment().name("dev").description("dev"), app.id, superPerson)
    }
  }

  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
  }

  def "when i have a string feature and i add alternating strategies at the same history point they work"() {
    given: "i create a string feature"
      def feature = applicationSqlApi.createApplicationLevelFeature(app.id,
        new CreateFeature().name("str1-feature").description("str1-feature").key("FSTR1").valueType(FeatureValueType.STRING), superPerson, Opts.empty())

    and: "i set the value of the feature"
      def fv1 = featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key,
        new FeatureValue().locked(false).value("fred").retired(false), perms)
      def fv2 = featureSqlApi.getFeatureValueForEnvironment(env.id, feature.key, Opts.empty())
    when: "i update the value of the feature and update the rollout strategies"
      def fvUpdated = featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key,
        fv1.value("mary").retired(false).rolloutStrategies([
        new RolloutStrategy().name("rs1").percentage(20).value(10)
      ]), perms)
    and: "i update the value of the feature and add another rollout strategy"
      def fvFromHistory = featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key, fv2.rolloutStrategies([
        new RolloutStrategy().name("rs2").percentage(15).value(6)
      ]), perms)
    then:
      fvFromHistory.rolloutStrategies.size() == 2
      fvFromHistory.rolloutStrategies.find({it.name == 'rs1'}).percentage == 20
      fvFromHistory.rolloutStrategies.find({it.name == 'rs1'}).value == 10
      fvFromHistory.rolloutStrategies.find({it.name == 'rs2'}).value == 6
      fvFromHistory.rolloutStrategies.find({it.name == 'rs2'}).percentage == 15
      fvFromHistory.value == 'mary'
      fvUpdated.value == 'mary'
  }

  def "when i update a boolean feature value and then update it again with the historical version, nothing changes"() {
    given: "i create a feature"
      def feature = applicationSqlApi.createApplicationLevelFeature(app.id,
        new CreateFeature().name("bool-feature").description("bool-feature").key("FBOOL").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    and: "i get the feature value"
      def fv = featureSqlApi.getFeatureValueForEnvironment(env.id, feature.key, Opts.empty())
      def fv2 = featureSqlApi.getFeatureValueForEnvironment(env.id, feature.key, Opts.empty())
    when: "i update the  feature"
      fv.value( false).locked(false)
      def firstUpdate = featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key, fv, perms)
    and: "i update the historical record but don't change anything, which should have it detect there are no changed and ignore it"
      featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key, fv2, perms)
    then:
      !featureSqlApi.getFeatureValueForEnvironment(env.id, feature.key, Opts.empty()).value
      featureSqlApi.getFeatureValueForEnvironment(env.id, feature.key, Opts.empty()).version == firstUpdate.version
  }

  def "when an update comes in from the test sdk, it will process and be stored in the historical database"() {
    given: "i create a feature"
      def feature = applicationSqlApi.createApplicationLevelFeature(app.id,
        new CreateFeature().name("testsdk-feature").description("testsdk-feature").key("TESTSDK-BOOL").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    and: "we have a service account"
      def sa = serviceAccountApi.create(p1.id, superPerson, new CreateServiceAccount().name("testsdk")
            .description("some desc").permissions([new ServiceAccountPermission().environmentId(env.id)
              .permissions([RoleType.READ, RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK])]), Opts.empty())
      db.currentTransaction()?.commit()
    when: "i update the feature using the test-sdk api"
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, true, true, { type ->
        return new FeatureValue().retired(false).locked(false).value(true)
      })
    and:
      def value = featureSqlApi.getFeatureValueForEnvironment(env.id, feature.key, Opts.empty())
    then: "the feature has updated"
      value.value
      new FeatureHistorySqlApi().history(env.id, feature.id, value.id).size() == 2

  }

  // a service account with these roles in the environment (none: no access to it at all)
  // new values start locked in it, whatever their type
  Environment productionEnvironment() {
    def made = environmentSqlApi.create(new CreateEnvironment().name("live " + RandomStringUtils.randomAlphabetic(6))
      .description("isaan").production(true), app.id, superPerson)
    db.currentTransaction()?.commit()
    return made
  }

  def serviceAccount(String name, List<RoleType> roles, UUID envId = env.id) {
    def perms = roles == null ? [] : [new ServiceAccountPermission().environmentId(envId).permissions(roles)]
    def sa = serviceAccountApi.create(p1.id, superPerson, new CreateServiceAccount().name(name + "-" + RandomStringUtils.randomAlphabetic(6))
      .description("test sdk").permissions(perms), Opts.empty())
    db.currentTransaction()?.commit()
    return sa
  }

  // a string feature with a value and a strategy, optionally with its history removed (as values saved before
  // history was kept have none)
  def featureWithValue(String key, boolean withHistory) {
    def feature = applicationSqlApi.createApplicationLevelFeature(app.id,
      new CreateFeature().name(key).description(key).key(key).valueType(FeatureValueType.STRING), superPerson, Opts.empty())
    featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key,
      new FeatureValue().locked(false).value("kwong").retired(false)
        .rolloutStrategies([new RolloutStrategy().name("isaan").percentage(20).value("orm")]),
      new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK] as Set<RoleType>))
    if (!withHistory) {
      // (Ebean's query beans only work from enhanced code, so plain queries here)
      def fvId = db.find(DbFeatureValue).where().eq("environment.id", env.id).eq("feature.key", key).findOne().id
      db.find(DbFeatureValueVersion).where().eq("id.id", fvId).delete()
    }
    db.currentTransaction()?.commit()
    return feature
  }

  FeatureValue valueOf(String key) {
    return featureSqlApi.getFeatureValueForEnvironment(env.id, key, Opts.opts(FillOpts.RolloutStrategies))
  }

  def "a test sdk update from a service account with no access to the environment changes nothing"() {
    given:
      def feature = featureWithValue("TSDK-NOACCESS-" + withHistory, withHistory)
      def sa = serviceAccount("no-access", null)
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, true, false, { type ->
        new FeatureValue().locked(false).value("lingling")
      })
    then:
      valueOf(feature.key).value == "kwong"
    where:
      withHistory << [true, false]
  }

  def "a test sdk update uses the service account's own roles: one that may only read cannot change the value"() {
    given:
      def feature = featureWithValue("TSDK-READ-" + withHistory, withHistory)
      def sa = serviceAccount("read-only", [RoleType.READ])
      def before = valueOf(feature.key)
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, true, false, { type ->
        new FeatureValue().locked(false).value("lingling")
      })
      def after = valueOf(feature.key)
    then: "nothing is saved: not even a new version"
      noExceptionThrown()
      after.value == "kwong"
      after.version == before.version
      after.whoUpdated?.id?.id == before.whoUpdated?.id?.id
    where:
      withHistory << [true, false]
  }

  def "a test sdk lock or unlock needs the service account to have that role"() {
    given:
      def feature = featureWithValue("TSDK-LOCKROLE-" + locking, false)
      if (!locking) {
        def dbValue = db.find(DbFeatureValue).where().eq("environment.id", env.id).eq("feature.key", feature.key).findOne()
        dbValue.locked = true
        db.save(dbValue)
        db.currentTransaction()?.commit()
      }
      def sa = serviceAccount("no-lock-roles", [RoleType.READ, RoleType.CHANGE_VALUE])
      def before = valueOf(feature.key)
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, false, true, { type ->
        new FeatureValue().locked(locking)
      })
      def after = valueOf(feature.key)
    then:
      noExceptionThrown()
      after.locked == !locking
      after.version == before.version
    where:
      locking << [true, false]
  }

  def "a test sdk value change to a locked value is ignored, not retried as if it were a conflict"() {
    given: "a locked value (locked directly, so one with no history keeps none)"
      def feature = featureWithValue("TSDK-LOCKED-" + withHistory, withHistory)
      def dbValue = db.find(DbFeatureValue).where().eq("environment.id", env.id).eq("feature.key", feature.key).findOne()
      dbValue.locked = true
      db.save(dbValue)
      db.currentTransaction()?.commit()
      def sa = serviceAccount("fiona", [RoleType.READ, RoleType.CHANGE_VALUE])
      def before = valueOf(feature.key)
    and: "an update api that counts its calls"
      def calls = 0
      def counting = Stub(UpdateFeatureApi) {
        onlyUpdateFeatureValueForEnvironment(_, _, _, _, _) >> { args ->
          calls++
          updateFeatureApi.onlyUpdateFeatureValueForEnvironment(*args)
        }
      }
    when:
      new TestSDKFeatureUpdateServiceImpl(counting).updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key,
        true, false, { type -> new FeatureValue().locked(false).value("lingling") })
      def after = valueOf(feature.key)
    then:
      before.locked
      calls == 0
      after.value == "kwong"
      after.version == before.version
    where:
      withHistory << [true, false]
  }

  def "a test sdk update can unlock a value and change it at once"() {
    given:
      def feature = featureWithValue("TSDK-UNLOCK-CHANGE", true)
      featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key,
        valueOf(feature.key).locked(true),
        new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK] as Set<RoleType>))
      db.currentTransaction()?.commit()
      def sa = serviceAccount("uni", [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.UNLOCK])
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, true, true, { type ->
        new FeatureValue().locked(false).value("lingling")
      })
      def after = valueOf(feature.key)
    then:
      !after.locked
      after.value == "lingling"
  }

  def "a test sdk lock on a value with no history leaves its value, strategies and retired alone"() {
    given:
      def feature = featureWithValue("TSDK-LOCK-NOHIST", false)
      def sa = serviceAccount("locker", [RoleType.READ, RoleType.LOCK])
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, false, true, { type ->
        new FeatureValue().locked(true)
      })
      def value = valueOf(feature.key)
    then:
      value.locked
      value.value == "kwong"
      value.rolloutStrategies*.name == ["isaan"]
  }

  def "a test sdk value change on a value with no history keeps its strategies and does not unretire it"() {
    given:
      def feature = featureWithValue("TSDK-VALUE-NOHIST", false)
      def dbValue = db.find(DbFeatureValue).where().eq("environment.id", env.id).eq("feature.key", feature.key).findOne()
      dbValue.retired = true
      db.save(dbValue)
      db.currentTransaction()?.commit()
      def sa = serviceAccount("changer", [RoleType.READ, RoleType.CHANGE_VALUE])
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, true, false, { type ->
        new FeatureValue().locked(false).value("lingling")
      })
      def value = valueOf(feature.key)
    then:
      value.value == "lingling"
      value.rolloutStrategies*.name == ["isaan"]
      value.retired
  }

  def "a test sdk value change from a service account with only #role is #outcome"() {
    given:
      def feature = featureWithValue("TSDK-" + role, true)
      def sa = serviceAccount("chago", [role])
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key, true, false, { type ->
        new FeatureValue().locked(false).retired(true).value("lingling")
      })
      def value = valueOf(feature.key)
    then: "and whatever it can do, it never retires"
      value.value == (outcome == "saved" ? "lingling" : "kwong")
      !value.retired
    where:
      role               || outcome
      RoleType.SET_VALUE || "saved"
      RoleType.RETIRE    || "ignored"
  }

  def "a test sdk update that loses a race with another change is tried again"() {
    given: "an update api that reports a concurrent change the first time"
      def feature = featureWithValue("TSDK-RETRY", true)
      def sa = serviceAccount("retrier", [RoleType.READ, RoleType.CHANGE_VALUE])
      def calls = 0
      def racing = Stub(UpdateFeatureApi) {
        onlyUpdateFeatureValueForEnvironment(_, _, _, _, _) >> { args ->
          if (calls++ == 0) throw new OptimisticLockingException()
          updateFeatureApi.onlyUpdateFeatureValueForEnvironment(*args)
        }
      }
    when:
      new TestSDKFeatureUpdateServiceImpl(racing).updateFeatureFromTestSdk(sa.apiKeyServerSide, env.id, feature.key,
        true, false, { type -> new FeatureValue().locked(false).value("lingling") })
    then:
      calls == 2
      valueOf(feature.key).value == "lingling"
  }

  def "retiring a locked value with no history is refused, as it is for one with history"() {
    given: "a locked value (locked through the api when it has history, which records it; else directly)"
      def feature = featureWithValue("RETIRE-LOCKED-" + withHistory, withHistory)
      def admin = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK] as Set<RoleType>)
      if (withHistory) {
        featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key, valueOf(feature.key).locked(true), admin)
      } else {
        def dbValue = db.find(DbFeatureValue).where().eq("environment.id", env.id).eq("feature.key", feature.key).findOne()
        dbValue.locked = true
        db.save(dbValue)
      }
      db.currentTransaction()?.commit()
    when: "the admin UI sends it back retired, still locked"
      featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key, valueOf(feature.key).retired(true), admin)
    then:
      thrown(FeatureApi.LockedException)
      !valueOf(feature.key).retired
    when: "it is unlocked in the same update"
      featureSqlApi.updateFeatureValueForEnvironment(env.id, feature.key,
        valueOf(feature.key).retired(true).locked(false), admin)
    then:
      valueOf(feature.key).retired
      !valueOf(feature.key).locked
    where:
      withHistory << [true, false]
  }

  def "a test sdk update makes a missing boolean value as it would have started, then changes it"() {
    given: "a production environment, where new values start locked, and a boolean feature whose value there is missing"
      def production = productionEnvironment()
      def feature = applicationSqlApi.createApplicationLevelFeature(app.id,
        new CreateFeature().name("TSDK-NO-BOOL").description("x").key("TSDK-NO-BOOL").valueType(FeatureValueType.BOOLEAN),
        superPerson, Opts.empty())
      def fvId = db.find(DbFeatureValue).where().eq("environment.id", production.id).eq("feature.key", feature.key).findOne().id
      db.find(DbFeatureValueVersion).where().eq("id.id", fvId).delete()
      db.find(DbFeatureValue, fvId).delete()
      db.currentTransaction()?.commit()
      def sa = serviceAccount("chago", [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK], production.id)
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, production.id, feature.key, true, true, { type ->
        new FeatureValue().locked(false).value(true)
      })
    then: "made locked and false, then unlocked and set by the update, so it has two history entries"
      def made = db.find(DbFeatureValue).where().eq("environment.id", production.id).eq("feature.key", feature.key).findOne()
      made.defaultValue == 'true'
      !made.locked
      db.find(DbFeatureValueVersion).where().eq("id.id", made.id).findList()*.locked == [true, false]
  }

  def "a test sdk update can't set a missing boolean value without the role to unlock it, where it starts locked"() {
    given: "a production environment, where new values start locked, and a boolean feature whose value there is missing"
      def production = productionEnvironment()
      def feature = applicationSqlApi.createApplicationLevelFeature(app.id,
        new CreateFeature().name("TSDK-NO-BOOL2").description("x").key("TSDK-NO-BOOL2").valueType(FeatureValueType.BOOLEAN),
        superPerson, Opts.empty())
      def fvId = db.find(DbFeatureValue).where().eq("environment.id", production.id).eq("feature.key", feature.key).findOne().id
      db.find(DbFeatureValueVersion).where().eq("id.id", fvId).delete()
      db.find(DbFeatureValue, fvId).delete()
      db.currentTransaction()?.commit()
      def sa = serviceAccount("kornaphat", [RoleType.READ, RoleType.CHANGE_VALUE], production.id)
    when:
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, production.id, feature.key, true, false, { type ->
        new FeatureValue().value(true)
      })
    then:
      def made = db.find(DbFeatureValue).where().eq("environment.id", production.id).eq("feature.key", feature.key).findOne()
      made.defaultValue == 'false'
      made.locked
  }

  def "a test sdk value change makes a missing value retired where its environment's policy says, and leaves it retired"() {
    given: "an environment whose policy says new values start retired, and a string feature whose value there is missing"
      // a portfolio of its own: other specs may archive the shared one
      def portfolio = portfolioSqlApi.createPortfolio(new CreatePortfolio().name("omu " + RandomStringUtils.randomAlphabetic(6))
        .description("omu"), Opts.empty(), superuser)
      def application = applicationSqlApi.createApplication(portfolio.id, new CreateApplication()
        .name("uni " + RandomStringUtils.randomAlphabetic(6)).description("uni"), superPerson)
      def policy = new EnvironmentPolicySqlApi(convertUtils).create(portfolio.id, new CreateEnvironmentPolicy()
        .name("retired " + RandomStringUtils.randomAlphabetic(6)).retireDefault(true), superPerson)
      def retiring = environmentSqlApi.create(new CreateEnvironment().name("isaan " + RandomStringUtils.randomAlphabetic(6))
        .description("isaan").policyId(policy.id), application.id, superPerson)
      def feature = applicationSqlApi.createApplicationLevelFeature(application.id,
        new CreateFeature().name("TSDK-RETIRED").description("x").key("TSDK-RETIRED").valueType(FeatureValueType.STRING),
        superPerson, Opts.empty())
      def fvId = db.find(DbFeatureValue).where().eq("environment.id", retiring.id).eq("feature.key", feature.key).findOne().id
      db.find(DbFeatureValueVersion).where().eq("id.id", fvId).delete()
      db.find(DbFeatureValue, fvId).delete()
      db.currentTransaction()?.commit()
      def sa = serviceAccountApi.create(portfolio.id, superPerson, new CreateServiceAccount()
        .name("fiona-" + RandomStringUtils.randomAlphabetic(6)).description("test sdk")
        .permissions([new ServiceAccountPermission().environmentId(retiring.id).permissions([RoleType.READ, RoleType.CHANGE_VALUE])]),
        Opts.empty())
      db.currentTransaction()?.commit()
    when: "it changes only the value, and so sends nothing of retired"
      testSdkApi.updateFeatureFromTestSdk(sa.apiKeyServerSide, retiring.id, feature.key, true, false, { type ->
        new FeatureValue().value("juad")
      })
    then: "made retired, and still retired once its value is changed"
      def made = db.find(DbFeatureValue).where().eq("environment.id", retiring.id).eq("feature.key", feature.key).findOne()
      made.defaultValue == "juad"
      made.retired
      db.find(DbFeatureValueVersion).where().eq("id.id", made.id).findList()*.retired == [true, true]
  }
}
