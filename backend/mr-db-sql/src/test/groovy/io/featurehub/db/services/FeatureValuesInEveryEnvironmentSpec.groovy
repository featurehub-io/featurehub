package io.featurehub.db.services

import io.ebean.Database
import io.ebean.PersistenceContextScope
import io.ebean.datasource.DataSourceConfig
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.dacha.model.PublishFeatureValue
import io.featurehub.dacha.model.PublishFeatureValues
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.model.DbAfterMigrationJob
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.db.publish.CommonCacheGenerator
import io.featurehub.db.publish.DbCacheSource
import io.featurehub.db.publish.FeatureModelWalker
import io.featurehub.db.utils.ComplexUpdateMigrations
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheBroadcast
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.utils.ExecutorSupplier
import org.apache.commons.lang3.RandomStringUtils
import org.glassfish.hk2.api.IterableProvider
import org.glassfish.hk2.api.ServiceLocator

import java.time.Instant
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Every feature has a value in every environment of its application, whatever its type: one is made as the feature is
 * created, as an environment is created and as an archived feature is restored, and the backfill job makes those
 * missing from data written before.
 */
class FeatureValuesInEveryEnvironmentSpec extends Base2Spec {
  ApplicationSqlApi appApi
  EnvironmentSqlApi environmentSqlApi
  DbApplication app
  UUID productionId
  UUID devId
  Person orm
  ExecutorService publishing

  def setup() {
    db.currentTransaction().commitAndContinue()
    appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, internalFeatureApi, featureMessagingPublisher)
    environmentSqlApi = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, internalFeatureApi,
      Mock(WebhookEncryptionService))

    def portfolio = new DbPortfolio.Builder().name("Omu and Co " + ranName()).whoCreated(dbSuperPerson)
      .organization(new QDbOrganization().findOne()).build()
    db.save(portfolio)
    app = new DbApplication.Builder().whoCreated(dbSuperPerson).portfolio(portfolio).name("always wonder " + ranName()).build()
    db.save(app)
    db.currentTransaction().commitAndContinue()

    productionId = environmentSqlApi.create(new CreateEnvironment().description("isaan").name("production")
      .production(true), app.id, superPerson).id
    devId = environmentSqlApi.create(new CreateEnvironment().description("khon kaen").name("dev"), app.id, superPerson).id

    def ormPerson = new DbPerson.Builder().email(ranName() + "-orm@kornaphat.example").name("Orm Kornaphat").build()
    db.save(ormPerson)
    orm = convertUtils.toPerson(ormPerson)
    db.currentTransaction().commitAndContinue()
  }

  static String key(String prefix) {
    return prefix + "_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
  }

  Feature createFeature(String key, FeatureValueType type, Person person = superPerson) {
    appApi.createApplicationFeature(app.id, new CreateFeature().key(key).name("Kwong Pastry").description("chago")
      .valueType(type), person, Opts.empty())
    return appApi.getApplicationFeatureByKey(app.id, key, Opts.empty())
  }

  DbFeatureValue value(UUID envId, String key) {
    // as stored, not as this test last read it
    return db.find(DbFeatureValue).setPersistenceContextScope(PersistenceContextScope.QUERY)
      .where().eq("environment.id", envId).eq("feature.key", key).findOne()
  }

  List<DbFeatureValueVersion> history(DbFeatureValue fv) {
    return db.find(DbFeatureValueVersion).where().eq("id.id", fv.id).orderBy("id.version").findList()
  }

  // a feature, in the application but with no values, as in data from before every feature had them
  DbApplicationFeature featureWithNoValues(String key, FeatureValueType type) {
    def feature = new DbApplicationFeature.Builder().key(key).name("Keep Silent").parentApplication(app)
      .valueType(type).build()
    db.save(feature)
    return feature
  }

  def "a new #type feature starts with a value in every environment, each with its history entry and webhook"() {
    given:
      def key = key("TOFU")
      List<FeatureMessagingParameter> published = []
    when:
      createFeature(key, type)
    then:
      2 * featureMessagingPublisher.publish(_, _) >> { FeatureMessagingParameter p, UUID org -> published.add(p) }
      [productionId, devId].every { envId ->
        def fv = value(envId, key)
        def locked = envId == productionId
        fv.defaultValue == defaultValue && fv.locked == locked && !fv.retired &&
          history(fv)*.locked == [locked] && history(fv)[0].whoUpdated.id == superPerson.id.id
      }
      published*.featureValue*.environment*.id.sort() == [productionId, devId].sort()
      published.every { it.operation == FeatureMessagingOperation.CREATE &&
        it.lockUpdate.updated == (it.featureValue.environment.id == productionId) &&
        it.defaultValueUpdate.updated == defaultValue }
    where:
      type                     | defaultValue
      FeatureValueType.BOOLEAN | 'false'
      FeatureValueType.STRING  | null
      FeatureValueType.NUMBER  | null
      FeatureValueType.JSON    | null
  }

  def "a new feature has no value in an archived environment"() {
    given:
      def archived = environmentSqlApi.create(new CreateEnvironment().description("uni").name("old"), app.id, superPerson).id
      archiveStrategy.archiveEnvironment(db.find(DbEnvironment, archived))
      db.currentTransaction().commitAndContinue()
      def key = key("UNI")
    when:
      createFeature(key, FeatureValueType.STRING)
    then:
      value(archived, key) == null
      value(productionId, key) != null
  }

  def "someone who can't lock in an environment still creates a feature locked there, as its policy says it starts"() {
    given: "orm has no roles in either environment"
      def key = key("JUAD")
    when:
      createFeature(key, FeatureValueType.BOOLEAN, orm)
    then:
      [productionId, devId].every { envId ->
        def fv = value(envId, key)
        fv.locked == (envId == productionId) && fv.whoUpdated.id == orm.id.id
      }
  }

  def "a new environment gets a value for every feature, whatever its type, with history but no webhook"() {
    given:
      def keys = [BOOLEAN: key("FIONA"), STRING: key("CHAR_SIU"), NUMBER: key("ABU"), JSON: key("FWEND")]
      keys.each { type, key -> createFeature(key, FeatureValueType.valueOf(type)) }
      db.currentTransaction().commitAndContinue()
    when:
      def stagingId = environmentSqlApi.create(new CreateEnvironment().description("sirilak").name("staging"),
        app.id, superPerson).id
    then:
      0 * featureMessagingPublisher.publish(_, _)
      keys.every { type, key ->
        def fv = value(stagingId, key)
        fv.defaultValue == (type == 'BOOLEAN' ? 'false' : null) && !fv.locked && history(fv).size() == 1
      }
  }

  def "restoring an archived feature gives it a value in the environments made while it was archived"() {
    given: "a string feature, with values in production and dev, is archived"
      def key = key("ORMKORN")
      def feature = createFeature(key, FeatureValueType.STRING)
      def productionVersion = value(productionId, key).version
      appApi.deleteApplicationFeature(app.id, key)
      def archived = appApi.getApplicationFeatures(app.id, Opts.opts(FillOpts.Archived)).find { it.id == feature.id }
    and: "an environment is made while it is archived"
      def stagingId = environmentSqlApi.create(new CreateEnvironment().description("sethratanapong").name("staging"),
        app.id, superPerson).id
      db.currentTransaction().commitAndContinue()
      assert value(stagingId, key) == null
      List<FeatureMessagingParameter> published = []
    when:
      appApi.updateApplicationFeature(app.id, new Feature().id(archived.id).key(key).name(archived.name)
        .valueType(archived.valueType).version(archived.version), true, orm, Opts.empty())
    then: "only staging's value is made, in orm's name, with its webhook"
      1 * featureMessagingPublisher.publish(_, _) >> { FeatureMessagingParameter p, UUID org -> published.add(p) }
      with(value(stagingId, key)) {
        defaultValue == null && !locked && whoUpdated.id == orm.id.id
      }
      history(value(stagingId, key)).size() == 1
      value(productionId, key).version == productionVersion
      published[0].featureValue.environment.id == stagingId
      published[0].operation == FeatureMessagingOperation.CREATE
  }

  def "the backfill gives each feature a value, as Edge served a missing one, in every environment that has none"() {
    given: "a string and a boolean feature with no values, and a feature that has its values"
      def string = featureWithNoValues(key("LINGLING"), FeatureValueType.STRING)
      def bool = featureWithNoValues(key("KWONG"), FeatureValueType.BOOLEAN)
      def withValues = createFeature(key("ORM"), FeatureValueType.STRING)
      def withValuesVersion = value(productionId, withValues.key).version
    and: "an archived feature and an archived environment, which get none"
      def archivedFeature = featureWithNoValues(key("SIRILAK"), FeatureValueType.STRING)
      archivedFeature.whenArchived = LocalDateTime.now()
      db.save(archivedFeature)
      def archivedEnv = environmentSqlApi.create(new CreateEnvironment().description("uni").name("old"), app.id, superPerson).id
      archiveStrategy.archiveEnvironment(db.find(DbEnvironment, archivedEnv))
      db.find(DbFeatureValue).where().eq("environment.id", archivedEnv).delete()
      db.currentTransaction().commitAndContinue()
      def envVersions = [productionId, devId].collectEntries { [it, db.find(DbEnvironment, it).version] }
    and:
      def published = []
      def cache = Mock(CacheSource) {
        updateEnvironment(_, PublishAction.UPDATE) >> { DbEnvironment env, PublishAction action -> published.add(env.id) }
      }
      def irina = new DbPerson.Builder().email(ranName() + "-irina@omu.example").name("Irina").build()
      db.save(irina)
      db.currentTransaction().commitAndContinue()
      def backfill = new FeatureValueBackfill(convertUtils, internalFeatureApi,
        Mock(InternalPersonApi) { findSuperUserToBlame(_) >> irina }, cache)
    when:
      backfill.backfill()
    then: "every value made has no value, is unlocked and not retired, with a history entry in a superuser's name"
      [productionId, devId].every { envId ->
        [string, bool].every { feature ->
          def fv = value(envId, feature.key)
          fv.defaultValue == null && !fv.locked && !fv.retired && fv.whoUpdated.id == irina.id &&
            history(fv).size() == 1
        }
      }
    and: "the value that was there is untouched, and nothing is made for the archived feature or environment"
      value(productionId, withValues.key).version == withValuesVersion
      value(productionId, archivedFeature.key) == null
      value(archivedEnv, string.key) == null
    and: "each environment is published to Edge once, at a new version, and no webhook is sent"
      published.findAll { it in [productionId, devId, archivedEnv] }.sort() == [productionId, devId].sort()
      [productionId, devId].every { def env = db.find(DbEnvironment, it); env.refresh(); env.version > envVersions[it] }
      0 * featureMessagingPublisher.publish(_, _)
    when: "it runs again"
      published.clear()
      backfill.backfill()
    then: "there is nothing more to do for these environments"
      published.findAll { it in [productionId, devId] }.isEmpty()
      history(value(productionId, string.key)).size() == 1
  }

  def "the backfill in an organisation with no superuser makes the values in the name of the application's creator"() {
    given:
      def string = featureWithNoValues(key("CHAGO"), FeatureValueType.STRING)
      db.currentTransaction().commitAndContinue()
      def backfill = new FeatureValueBackfill(convertUtils, internalFeatureApi,
        Mock(InternalPersonApi) { findSuperUserToBlame(_) >> { throw new NoSuchElementException("no superuser") } },
        Mock(CacheSource))
    when:
      backfill.backfill()
    then:
      def fv = value(productionId, string.key)
      fv != null
      fv.whoUpdated.id == db.find(io.featurehub.db.model.DbApplication, app.id).whoCreated.id
  }

  def "an environment the backfill can't do is left for the next start, and the others are still done"() {
    given:
      def string = featureWithNoValues(key("TOFU"), FeatureValueType.STRING)
      db.currentTransaction().commitAndContinue()
      def irina = new DbPerson.Builder().email(ranName() + "-irina@omu.example").name("Irina").build()
      db.save(irina)
      db.currentTransaction().commitAndContinue()
      def backfill = new FeatureValueBackfill(convertUtils, internalFeatureApi,
        Mock(InternalPersonApi) { findSuperUserToBlame(_) >> irina }, Mock(CacheSource)) {
        @Override
        int backfillEnvironment(UUID envId, Map<UUID, DbPerson> blame) {
          if (envId == productionId) throw new IllegalStateException("isaan is unreachable")
          return super.backfillEnvironment(envId, blame)
        }
      }
    when:
      backfill.backfill()
    then: "it doesn't fail the job, so the jobs after it still run"
      notThrown(Exception)
    and: "the other environment has its value, and production is left as it was"
      value(devId, string.key) != null
      value(productionId, string.key) == null
  }

  def "an environment the job couldn't do gets its values on a later start, once the job is done"() {
    given: "the job has run and is marked done, but production was left without its value"
      def string = featureWithNoValues(key("FWEND"), FeatureValueType.STRING)
      def job = new DbAfterMigrationJob()
      job.id = 7
      job.jobName = "backfill-feature-values"
      job.completed = true
      db.save(job)
      def irina = new DbPerson.Builder().email(ranName() + "-irina@omu.example").name("Irina").build()
      db.save(irina)
      db.currentTransaction().commitAndContinue()
      def backfill = new FeatureValueBackfill(convertUtils, internalFeatureApi,
        Mock(InternalPersonApi) { findSuperUserToBlame(_) >> irina }, Mock(CacheSource))
      def server = Stub(ServiceLocator) {
        getService(Database) >> db
        getService(FeatureValueBackfill) >> backfill
      }
    when: "the server starts again"
      new ComplexUpdateMigrations().startUp(server)
    then: "the values missing are made"
      value(productionId, string.key) != null
      value(devId, string.key) != null
    cleanup:
      db.find(DbAfterMigrationJob).where().idEq(7).delete()
  }

  // publishes as the server does: once whatever transaction is open commits, on a thread of its own, and to [sent]
  CacheSource publisherSendingTo(Queue<PublishFeatureValue> featuresSent, Queue<PublishEnvironment> environmentsSent) {
    def broadcaster = Stub(CacheBroadcast) {
      publishFeatures(_) >> { PublishFeatureValues sent -> featuresSent.addAll(sent.features) }
      publishEnvironment(_) >> { PublishEnvironment sent -> environmentsSent.add(sent) }
    }
    publishing = Executors.newFixedThreadPool(2)
    def dsConfig = new DataSourceConfig()
    dsConfig.maxConnections = 4
    def publisher = new DbCacheSource(convertUtils, dsConfig,
      Stub(IterableProvider) { iterator() >> { [broadcaster].iterator() } } as IterableProvider<CacheBroadcast>,
      new CacheSourceFeatureGroupSqlApi(), Stub(FeatureModelWalker), Stub(CommonCacheGenerator),
      Stub(ExecutorSupplier) { executorService(_) >> publishing })
    publisher.publishInit()
    return publisher
  }

  // a request has no transaction around it, as a test does: what it publishes would wait for the test's to commit
  void endTestTransaction() {
    db.currentTransaction().commit()
  }

  void waitForPublishing() {
    publishing.shutdown()
    assert publishing.awaitTermination(60, TimeUnit.SECONDS)
  }

  def cleanup() {
    publishing?.shutdown()
  }

  FeatureSqlApi featureSqlApi(CacheSource publisher = cacheSource) {
    def validator = Mock(RolloutStrategyValidator) {
      validateStrategies(*_) >> new RolloutStrategyValidator.ValidationFailure()
    }
    return new FeatureSqlApi(convertUtils, validator, Mock(CacheSourceFeatureGroupApi),
      new UpdateFeatureApiImpl(convertUtils, publisher, featureMessagingPublisher))
  }

  def "what a refused save across environments stored is still published, whether made for it or changed by it"() {
    given: "a boolean feature with a value in dev, but none in production, whose policy locks new values"
      def key = key("LINGORM")
      createFeature(key, FeatureValueType.BOOLEAN)
      def missing = value(productionId, key)
      db.find(DbFeatureValueVersion).where().eq("id.id", missing.id).delete()
      db.find(DbFeatureValue).where().idEq(missing.id).delete()
      db.currentTransaction().commitAndContinue()
      def sent = new ConcurrentLinkedQueue<PublishFeatureValue>()
      def features = featureSqlApi(publisherSendingTo(sent, new ConcurrentLinkedQueue<>()))
    when: "dev and production are turned on, which is refused as its value is made locked"
      features.updateAllFeatureValuesByApplicationForKey(app.id, key, [
        convertUtils.toFeatureValue(value(devId, key)).environmentId(devId).value(true).valueBoolean(true),
        new FeatureValue().key(key).environmentId(productionId).valueBoolean(true).locked(true)
      ], superPerson, Opts.empty())
    then:
      thrown(FeatureApi.LockedException)
    when:
      waitForPublishing()
    then: "both are stored, and Edge is sent both as they are stored"
      with(value(productionId, key)) { defaultValue == "false" && locked }
      value(devId, key).defaultValue == "true"
      sent.collectEntries { [it.environmentId, [it.feature.value.version, it.feature.value.locked, it.feature.value.value]] } ==
        [(productionId): [1L, true, false], (devId): [2L, false, true]]
      sent.size() == 2
  }

  def "a value made for a change has its CREATE webhook, once, whether the change is then #outcome"() {
    given:
      def key = key("KORNAPHAT")
      featureWithNoValues(key, FeatureValueType.BOOLEAN)
      db.currentTransaction().commitAndContinue()
      List<FeatureMessagingParameter> published = []
    when:
      Exception refused = null
      try {
        featureSqlApi().createFeatureValueForEnvironment(productionId, key,
          new FeatureValue().key(key).valueBoolean(true).locked(outcome == "refused"),
          new PersonFeaturePermission(superPerson, RoleType.values().toList() as Set))
      } catch (FeatureApi.LockedException e) {
        refused = e
      }
    then:
      featureMessagingPublisher.publish(_, _) >> { FeatureMessagingParameter p, UUID org -> published.add(p) }
      (refused != null) == (outcome == "refused")
      published*.operation == operations
    and: "the CREATE says how the value started, and isn't changed by what follows"
      with(published[0]) {
        lockUpdate.updated && defaultValueUpdate.updated == "false" && versionUpdate.updated == 1L &&
          versionUpdate.previous == null && featureValue.locked && featureValue.defaultValue == "false" &&
          featureValue.environment.id == productionId
      }
    where:
      outcome   | operations
      "made"    | [FeatureMessagingOperation.CREATE, FeatureMessagingOperation.UPDATE]
      "refused" | [FeatureMessagingOperation.CREATE]
  }

  def "a new environment is published once, with its values, and not a feature at a time"() {
    given:
      def keys = [key("LING"), key("ORM"), key("CHAGO")]
      createFeature(keys[0], FeatureValueType.BOOLEAN)
      createFeature(keys[1], FeatureValueType.STRING)
      createFeature(keys[2], FeatureValueType.NUMBER)
      db.currentTransaction().commitAndContinue()
      def features = new ConcurrentLinkedQueue<PublishFeatureValue>()
      def environments = new ConcurrentLinkedQueue<PublishEnvironment>()
      def api = new EnvironmentSqlApi(db, convertUtils, publisherSendingTo(features, environments), archiveStrategy,
        internalFeatureApi, Mock(WebhookEncryptionService))
      endTestTransaction()
    when:
      def stagingId = api.create(new CreateEnvironment().description("sirilak").name("staging"), app.id, superPerson).id
      waitForPublishing()
    then:
      features.isEmpty()
      environments*.environment*.id == [stagingId]
      environments[0].featureValues.collectEntries { [it.feature.key, it.value?.version] } == keys.collectEntries { [it, 1L] }
  }

  def "a new environment whose values can't be made is still published, as it is stored"() {
    given:
      createFeature(key("JUAD"), FeatureValueType.STRING)
      db.currentTransaction().commitAndContinue()
      def published = []
      def cache = Mock(CacheSource) {
        updateEnvironment(_, PublishAction.UPDATE) >> { DbEnvironment env, PublishAction action -> published.add(env.name) }
      }
      def failing = Mock(InternalFeatureApi) {
        createMissingFeatureValues(_ as Collection, _ as DbEnvironment, _) >> { throw new IllegalStateException("khon kaen") }
      }
      def api = new EnvironmentSqlApi(db, convertUtils, cache, archiveStrategy, failing, Mock(WebhookEncryptionService))
    when:
      api.create(new CreateEnvironment().description("sirilak").name("staging"), app.id, superPerson)
    then:
      thrown(IllegalStateException)
      published == ["staging"]
      db.find(DbEnvironment).where().eq("parentApplication.id", app.id).eq("name", "staging").exists()
  }

  def "a first value sent with no version is taken after #change, as no one has changed the value"() {
    given: "a feature whose value got another version, but wasn't changed"
      def key = key("SIRILAK")
      def feature = createFeature(key, FeatureValueType.STRING)
      def newKey = change == "a rename" ? key + "_NEW" : key
      def newType = change == "a change of type" ? FeatureValueType.NUMBER : FeatureValueType.STRING
      if (change == "a feature group's change") {
        internalFeatureApi.forceVersionBump([feature.id], productionId, dbSuperPerson)
      } else {
        appApi.updateApplicationFeature(app.id, key, feature.copy().key(newKey).valueType(newType), false, superPerson, Opts.empty())
      }
      db.currentTransaction().commitAndContinue()
      assert value(productionId, newKey).version == 2
      def first = new FeatureValue().key(newKey).locked(false)
    when:
      featureSqlApi().createFeatureValueForEnvironment(productionId, newKey,
        newType == FeatureValueType.NUMBER ? first.valueNumber(22.5) : first.valueString("tofu"),
        new PersonFeaturePermission(superPerson, RoleType.values().toList() as Set))
    then:
      value(productionId, newKey).defaultValue == (newType == FeatureValueType.NUMBER ? "22.5" : "tofu")
    where:
      change << ["a rename", "a change of type", "a feature group's change"]
  }

  def "a first value sent with no version is refused once someone has changed the value, even if it was changed back"() {
    given:
      def key = key("SETHRATANAPONG")
      createFeature(key, FeatureValueType.STRING)
      endTestTransaction()
      def features = featureSqlApi()
      ["kwong pastry", null].each { text ->
        features.createFeatureValueForEnvironment(devId, key,
          convertUtils.toFeatureValue(value(devId, key)).value(text).valueString(text),
          new PersonFeaturePermission(superPerson, RoleType.values().toList() as Set))
      }
      assert history(value(devId, key))*.defaultValue == [null, "kwong pastry", null]
    when:
      featureSqlApi().createFeatureValueForEnvironment(devId, key,
        new FeatureValue().key(key).locked(false).valueString("tofu"),
        new PersonFeaturePermission(superPerson, RoleType.values().toList() as Set))
    then:
      thrown(OptimisticLockingException)
      value(devId, key).defaultValue == null
  }

  def "on the start that runs the backfill job it runs once, and once again on the next"() {
    given:
      db.find(DbAfterMigrationJob).where().idEq(7).delete()
      def job = new DbAfterMigrationJob()
      job.id = 7
      job.jobName = "backfill-feature-values"
      job.completed = false
      db.save(job)
      endTestTransaction()
      def runs = 0
      // the first thing a run asks
      def conversions = Stub(Conversions) { hasOrganisation() >> { runs++; return false } }
      def backfill = new FeatureValueBackfill(conversions, internalFeatureApi, Mock(InternalPersonApi), Mock(CacheSource))
      def server = Stub(ServiceLocator) {
        getService(Database) >> db
        getService(FeatureValueBackfill) >> backfill
      }
    when:
      new ComplexUpdateMigrations().startUp(server)
    then:
      runs == 1
      db.find(DbAfterMigrationJob).where().idEq(7).eq("completed", true).exists()
    when: "the server starts again"
      new ComplexUpdateMigrations().startUp(server)
    then:
      runs == 2
    cleanup:
      db.find(DbAfterMigrationJob).where().idEq(7).delete()
  }

  def "two servers starting together make an environment's missing values once, and neither fails on the other's"() {
    given:
      def strings = (1..20).collect { featureWithNoValues(key("FWEND" + it), FeatureValueType.STRING) }
      db.currentTransaction().commitAndContinue()
      def start = new CyclicBarrier(2)
      def failures = new ConcurrentLinkedQueue<String>()
      def made = new ConcurrentLinkedQueue<Integer>()
      def people = Stub(InternalPersonApi) { findSuperUserToBlame(_) >> dbSuperPerson }
      def cache = Stub(CacheSource)
      def servers = (1..2).collect {
        def backfill = new FeatureValueBackfill(convertUtils, internalFeatureApi, people, cache) {
          @Override
          int backfillEnvironment(UUID envId, Map<UUID, DbPerson> blame) {
            start.await(10, TimeUnit.SECONDS)
            try {
              def count = super.backfillEnvironment(envId, blame)
              made.add(count)
              return count
            } catch (Exception e) {
              failures.add(e.toString())
              throw e
            }
          }
        }
        Thread.start { [productionId, devId].each { try { backfill.backfillEnvironment(it, [:]) } catch (Exception ignored) {} } }
      }
    when:
      servers*.join(30_000)
    then:
      failures.toList() == []
      made.toList().sort() == [0, 0, 20, 20]
      strings.every { value(productionId, it.key) != null && value(devId, it.key) != null }
  }

  def "saving a feature's values across its environments sets one that was missing"() {
    given: "a string feature with no values, in data from before every feature had them"
      def key = key("KEEP_SILENT")
      featureWithNoValues(key, FeatureValueType.STRING)
      db.currentTransaction().commitAndContinue()
    when: "values are saved, unlocked in production where they start locked, for both environments at once, as the Admin UI does"
      featureSqlApi().updateAllFeatureValuesByApplicationForKey(app.id, key, [
        new FeatureValue().key(key).environmentId(productionId).valueString("kwong pastry").locked(false),
        new FeatureValue().key(key).environmentId(devId).valueString("abu chicken").locked(true)
      ], superPerson, Opts.empty())
    then: "each has what was sent, with an entry for the value being made and one for the change"
      with(value(productionId, key)) {
        defaultValue == "kwong pastry" && !locked
      }
      with(value(devId, key)) {
        defaultValue == "abu chicken" && locked
      }
      history(value(productionId, key))*.defaultValue == [null, "kwong pastry"]
      history(value(devId, key))*.defaultValue == [null, "abu chicken"]
  }

  def "a change to a value someone else saves first is refused as a conflict, not an error"() {
    given:
      def key = key("OMU")
      createFeature(key, FeatureValueType.STRING)
      db.currentTransaction().commitAndContinue()
      def stale = value(devId, key)
      def change = convertUtils.toFeatureValue(stale).valueString("isaan")
    and: "it is saved by someone else after this request read it"
      db.sqlUpdate("update fh_env_feature_strategy set version = version + 1 where id = :id")
        .setParameter("id", stale.id).execute()
      db.currentTransaction().commitAndContinue()
    when:
      new UpdateFeatureApiImpl(convertUtils, cacheSource, featureMessagingPublisher)
        .onlyUpdateFeatureValueForEnvironment(change,
          new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE] as Set), stale, true, true)
    then:
      thrown(OptimisticLockingException)
  }

  def "the backfill makes the values of an environment that is no longer published, but doesn't publish it: #reason"() {
    given:
      def string = featureWithNoValues(key("LING"), FeatureValueType.STRING)
      def environment = db.find(DbEnvironment, productionId)
      def organisation = db.find(DbOrganization, org.id)
      if (reason == "unpublished") {
        environment.whenUnpublished = Instant.now()
        db.save(environment)
      } else {
        organisation.whenArchived = LocalDateTime.now()
        db.save(organisation)
      }
      db.currentTransaction().commitAndContinue()
    and:
      def published = []
      def cache = Mock(CacheSource) {
        updateEnvironment(_, _) >> { DbEnvironment env, PublishAction action -> published.add(env.id) }
      }
      def backfill = new FeatureValueBackfill(convertUtils, internalFeatureApi,
        Mock(InternalPersonApi) { findSuperUserToBlame(_) >> dbSuperPerson }, cache)
    when:
      backfill.backfill()
    then:
      value(productionId, string.key) != null
      value(devId, string.key) != null
      !published.contains(productionId)
      published.contains(devId) == devPublished
    cleanup:
      organisation.refresh()
      organisation.whenArchived = null
      db.save(organisation)
      db.currentTransaction().commitAndContinue()
    where:
      reason                  | devPublished
      "unpublished"           | true
      "archived organisation" | false
  }
}
