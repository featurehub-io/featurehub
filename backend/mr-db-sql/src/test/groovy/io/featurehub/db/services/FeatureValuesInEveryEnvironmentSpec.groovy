package io.featurehub.db.services

import io.ebean.Database
import io.featurehub.dacha.model.PublishAction
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.model.DbAfterMigrationJob
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.utils.ComplexUpdateMigrations
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import org.apache.commons.lang3.RandomStringUtils
import org.glassfish.hk2.api.ServiceLocator

import java.time.LocalDateTime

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

    productionId = environmentSqlApi.create(new CreateEnvironment().description("isaan").name("production"), app.id, superPerson).id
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
    return db.find(DbFeatureValue).where().eq("environment.id", envId).eq("feature.key", key).findOne()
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
        fv.defaultValue == defaultValue && fv.locked == locked && !fv.retired &&
          history(fv)*.locked == [locked] && history(fv)[0].whoUpdated.id == superPerson.id.id
      }
      published*.featureValue*.environment*.id.sort() == [productionId, devId].sort()
      published.every { it.operation == FeatureMessagingOperation.CREATE && it.lockUpdate.updated == locked &&
        it.defaultValueUpdate.updated == defaultValue }
    where:
      type                     | defaultValue | locked
      FeatureValueType.BOOLEAN | 'false'      | true
      FeatureValueType.STRING  | null         | false
      FeatureValueType.NUMBER  | null         | false
      FeatureValueType.JSON    | null         | false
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

  def "someone who can't lock in an environment still creates a feature locked there, as the environment says it starts"() {
    given: "orm has no roles in either environment"
      def key = key("JUAD")
    when:
      createFeature(key, FeatureValueType.BOOLEAN, orm)
    then:
      [productionId, devId].every { envId ->
        def fv = value(envId, key)
        fv.locked && fv.whoUpdated.id == orm.id.id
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
        def bool = type == 'BOOLEAN'
        fv.defaultValue == (bool ? 'false' : null) && fv.locked == bool && history(fv).size() == 1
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
}
