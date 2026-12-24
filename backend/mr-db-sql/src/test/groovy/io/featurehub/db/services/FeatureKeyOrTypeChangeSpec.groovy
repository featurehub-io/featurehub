package io.featurehub.db.services

import io.featurehub.dacha.model.PublishAction
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.DbEnvironment

import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import org.apache.commons.lang3.RandomStringUtils

/**
 * SDKs and webhooks only see the version of a feature's value, so changing a feature's key or type has to give each of
 * its values a new version, with a history record and a webhook, or nothing downstream can tell it changed.
 */
class FeatureKeyOrTypeChangeSpec extends Base2Spec {
  ApplicationSqlApi appApi
  EnvironmentSqlApi environmentSqlApi
  FeatureHistorySqlApi historyApi
  DbApplication app
  UUID productionId
  UUID devId
  Person orm

  def setup() {
    db.currentTransaction().commitAndContinue()
    appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, internalFeatureApi, featureMessagingPublisher)
    environmentSqlApi = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, internalFeatureApi,
      Mock(WebhookEncryptionService))
    historyApi = new FeatureHistorySqlApi()

    def portfolio = new DbPortfolio.Builder().name("Kwong Pastry " + ranName()).whoCreated(dbSuperPerson)
      .organization(new QDbOrganization().findOne()).build()
    db.save(portfolio)
    app = new DbApplication.Builder().whoCreated(dbSuperPerson).portfolio(portfolio).name("chago " + ranName()).build()
    db.save(app)
    db.currentTransaction().commitAndContinue()

    productionId = environmentSqlApi.create(new CreateEnvironment().description("isaan").name("production"), app.id, superPerson).id
    devId = environmentSqlApi.create(new CreateEnvironment().description("khon kaen").name("dev"), app.id, superPerson).id

    def ormPerson = new DbPerson.Builder().email(ranName() + "-orm@kornaphat.example").name("Orm Kornaphat").build()
    db.save(ormPerson)
    orm = convertUtils.toPerson(ormPerson)
  }

  // a boolean feature with a value in each environment, as creating one through the API gives it
  Feature createBooleanFeature(String key) {
    return createFeature(key, FeatureValueType.BOOLEAN, "false")
  }

  Feature createFeature(String key, FeatureValueType type, String value) {
    def appFeature = new DbApplicationFeature.Builder().key(key).name("Kwong Pastry").parentApplication(app)
      .valueType(type).build()
    db.save(appFeature)
    [productionId, devId].each { envId ->
      internalFeatureApi.saveFeatureValue(new DbFeatureValue(dbSuperPerson, false, appFeature,
        db.find(DbEnvironment, envId), value), false)
    }
    db.currentTransaction().commitAndContinue()
    return appApi.getApplicationFeatureByKey(app.id, key, Opts.empty())
  }

  Feature copyOf(Feature f) {
    return new Feature().id(f.id).key(f.key).name(f.name).valueType(f.valueType).version(f.version)
  }

  Map<UUID, DbFeatureValue> valuesByEnvironment(UUID featureId) {
    return db.find(DbFeatureValue).where().eq("feature.id", featureId).findList().collectEntries { [it.environment.id, it] }
  }

  // the versions as they are now: the values themselves are shared with the transaction, so they change under the test
  Map<UUID, Long> versionsByEnvironment(UUID featureId) {
    return valuesByEnvironment(featureId).collectEntries { envId, fv -> [envId, fv.version] }
  }

  def "changing a feature's key and type gives every value a new version, a history record and a webhook"() {
    given: "a boolean feature, which has a value in each environment"
      def key = "KWONG_PASTRY_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      def before = versionsByEnvironment(feature.id)
      def newKey = "LINGLING_PASTRY_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      List<FeatureMessagingParameter> published = []
    when: "orm changes its key and makes it a string"
      appApi.updateApplicationFeature(app.id, copyOf(feature).key(newKey).valueType(FeatureValueType.STRING), false,
        orm, Opts.empty())
      def after = valuesByEnvironment(feature.id)
      def history = historyApi.listHistory(app.id, [], [], [], [feature.id], 100, 0, false)
    then: "a webhook goes for each value, with the old and new key and type and the old and new version"
      2 * featureMessagingPublisher.publish(_, _) >> { FeatureMessagingParameter p, UUID org -> published.add(p) }
      published*.featureValue*.environment*.id as Set == [productionId, devId] as Set
      published.every { p ->
        p.keyUpdate.hasChanged && p.keyUpdate.previous == key && p.keyUpdate.updated == newKey &&
          p.valueTypeUpdate.hasChanged && p.valueTypeUpdate.previous == FeatureValueType.BOOLEAN &&
          p.valueTypeUpdate.updated == FeatureValueType.STRING &&
          p.versionUpdate.previous == before[p.featureValue.environment.id] &&
          p.versionUpdate.updated == before[p.featureValue.environment.id] + 1 &&
          !p.defaultValueUpdate.hasChanged && !p.lockUpdate.hasChanged && !p.retiredUpdate.hasChanged
      }
    and: "the feature is published once, after the values have their new versions"
      1 * cacheSource.publishFeatureChange({ it.id == feature.id }, PublishAction.UPDATE)
    and: "each value has a new version, made by orm, and is otherwise unchanged"
      after.keySet() == [productionId, devId] as Set
      after.every { envId, fv ->
        fv.version == before[envId] + 1 && fv.whoUpdated.id == orm.id.id &&
          fv.defaultValue == "false" && !fv.locked
      }
    and: "the history records the key and type of each version"
      def items = history.items.collectEntries { [it.envId, it.history] }
      items.keySet() == [productionId, devId] as Set
      items.values().every { versions ->
        versions.size() == 2 &&
          versions[0].key == key && versions[0].type == FeatureValueType.BOOLEAN && versions[0].value == false &&
          versions[1].key == newKey && versions[1].type == FeatureValueType.STRING && versions[1].value == "false" &&
          versions[1].who.id == orm.id.id
      }
  }

  def "changing only a feature's key is sent as a key change"() {
    given:
      def key = "TOFU_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      def before = versionsByEnvironment(feature.id)
      List<FeatureMessagingParameter> published = []
    when:
      appApi.updateApplicationFeature(app.id, copyOf(feature).key(key + "_CHAR_SIU"), false, orm, Opts.empty())
    then:
      2 * featureMessagingPublisher.publish(_, _) >> { FeatureMessagingParameter p, UUID org -> published.add(p) }
      published.every { it.keyUpdate.hasChanged && !it.valueTypeUpdate.hasChanged }
      valuesByEnvironment(feature.id).every { envId, fv -> fv.version == before[envId] + 1 }
  }

  def "changing anything else about a feature leaves its values alone"() {
    given:
      def key = "JUAD_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      def before = versionsByEnvironment(feature.id)
      def historyBefore = db.find(DbFeatureValueVersion).where().eq("feature.id", feature.id).findCount()
    when: "its name and description change"
      appApi.updateApplicationFeature(app.id, copyOf(feature).name("Abu Chicken Kwong").description("uni"), false,
        orm, Opts.empty())
    then:
      0 * featureMessagingPublisher.publish(_, _)
      valuesByEnvironment(feature.id).every { envId, fv -> fv.version == before[envId] }
      db.find(DbFeatureValueVersion).where().eq("feature.id", feature.id).findCount() == historyBefore
  }

  def "a value in an archived environment is left alone"() {
    given:
      def key = "FIONA_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      def before = versionsByEnvironment(feature.id)
      environmentSqlApi.delete(devId)
    when:
      appApi.updateApplicationFeature(app.id, copyOf(feature).valueType(FeatureValueType.STRING), false, orm, Opts.empty())
      def after = valuesByEnvironment(feature.id)
    then:
      1 * featureMessagingPublisher.publish({ FeatureMessagingParameter p -> p.featureValue.environment.id == productionId }, _)
      0 * featureMessagingPublisher.publish(_, _)
      after[productionId].version == before[productionId] + 1
      after[devId].version == before[devId]
  }

  def "unarchiving a feature under its own key is not a change of key"() {
    given: "a feature that has been archived, which adds a suffix to its key"
      def key = "FWEND_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      appApi.deleteApplicationFeature(app.id, key)
      def archived = appApi.getApplicationFeatures(app.id, Opts.opts(FillOpts.Archived))
        .find { it.id == feature.id }
      def before = versionsByEnvironment(feature.id)
    when: "it is unarchived under its original key"
      appApi.updateApplicationFeature(app.id, copyOf(archived).key(key), true, orm, Opts.empty())
    then:
      0 * featureMessagingPublisher.publish(_, _)
      valuesByEnvironment(feature.id).every { envId, fv -> fv.version == before[envId] }
  }

  def "unarchiving a feature under a different key is a change of key from its original key"() {
    given: "a feature that has been archived, which adds a suffix to its key"
      def key = "OMU_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def newKey = "OMU_AND_CO_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      appApi.deleteApplicationFeature(app.id, key)
      def archived = appApi.getApplicationFeatures(app.id, Opts.opts(FillOpts.Archived))
        .find { it.id == feature.id }
      def before = versionsByEnvironment(feature.id)
      List<FeatureMessagingParameter> published = []
    when: "it is unarchived under another key"
      appApi.updateApplicationFeature(app.id, copyOf(archived).key(newKey), true, orm, Opts.empty())
    then: "each value has a new version, and the webhook gives the key it had before it was archived"
      2 * featureMessagingPublisher.publish(_, _) >> { FeatureMessagingParameter p, UUID org -> published.add(p) }
      published.every { p ->
        p.keyUpdate.hasChanged && p.keyUpdate.previous == key && p.keyUpdate.updated == newKey &&
          !p.valueTypeUpdate.hasChanged
      }
      valuesByEnvironment(feature.id).every { envId, fv -> fv.version == before[envId] + 1 }
  }

  def "the history still lists a version whose value can't be read as the type it was recorded with"() {
    given: "a string feature whose value isn't a number"
      def key = "CHAR_SIU_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createFeature(key, FeatureValueType.STRING, "kwong pastry")
    when: "it is made a number, and then a string again"
      appApi.updateApplicationFeature(app.id, copyOf(feature).valueType(FeatureValueType.NUMBER), false, orm,
        Opts.empty())
      def asNumber = appApi.getApplicationFeatureByKey(app.id, key, Opts.empty())
      appApi.updateApplicationFeature(app.id, copyOf(asNumber).valueType(FeatureValueType.STRING), false, orm,
        Opts.empty())
      def history = historyApi.listHistory(app.id, [productionId], [], [], [feature.id], 100, 0, false)
    then: "the version recorded as a number shows the text it had"
      def versions = history.items[0].history
      versions*.type == [FeatureValueType.STRING, FeatureValueType.NUMBER, FeatureValueType.STRING]
      versions*.value == ["kwong pastry", "kwong pastry", "kwong pastry"]
  }

  def "a version recorded as a boolean whose value isn't true or false shows the text it had, not false"() {
    given: "a string feature whose value isn't a boolean"
      def key = "JUAD_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createFeature(key, FeatureValueType.STRING, "kwong pastry")
    when: "it is made a boolean, and then a string again"
      appApi.updateApplicationFeature(app.id, copyOf(feature).valueType(FeatureValueType.BOOLEAN), false, orm,
        Opts.empty())
      def asBoolean = appApi.getApplicationFeatureByKey(app.id, key, Opts.empty())
      appApi.updateApplicationFeature(app.id, copyOf(asBoolean).valueType(FeatureValueType.STRING), false, orm,
        Opts.empty())
      def history = historyApi.listHistory(app.id, [productionId], [], [], [feature.id], 100, 0, false)
    then: "the version recorded as a boolean shows the text it had"
      def versions = history.items[0].history
      versions*.type == [FeatureValueType.STRING, FeatureValueType.BOOLEAN, FeatureValueType.STRING]
      versions*.value == ["kwong pastry", "kwong pastry", "kwong pastry"]
  }

  def "a version recorded before the key and type were kept is read with the feature's current type"() {
    given: "a boolean feature whose history has no key or type, as it was before they were kept"
      def key = "ABU_CHICKEN_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      db.update(DbFeatureValueVersion).setNull("featureKey").setNull("valueType").where().eq("feature.id", feature.id)
        .update()
    when:
      def history = historyApi.listHistory(app.id, [productionId], [], [], [feature.id], 100, 0, false)
    then:
      def versions = history.items[0].history
      versions.size() == 1
      versions[0].key == null
      versions[0].type == null
      versions[0].value == false
  }

  def "a key or type change by someone who isn't known changes nothing"() {
    given:
      def key = "UNI_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      def before = versionsByEnvironment(feature.id)
      def stranger = new Person().id(new PersonId().id(UUID.randomUUID()))
    when:
      def result = appApi.updateApplicationFeature(app.id, copyOf(feature).key(key + "_KEEP_SILENT"), false, stranger,
        Opts.empty())
    then:
      result == null
      0 * featureMessagingPublisher.publish(_, _)
      appApi.getApplicationFeatureByKey(app.id, key, Opts.empty()) != null
      valuesByEnvironment(feature.id).every { envId, fv -> fv.version == before[envId] }
  }

  def "a value changed by someone else while the key changes is refused as changed elsewhere"() {
    given: "someone else saves a value while the key change is giving the values new versions"
      def key = "ALWAYS_WONDER_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      def valueChangedElsewhere = Stub(InternalFeatureApi) {
        saveFeatureValue(_, _) >> { DbFeatureValue fv, boolean forceUpdate ->
          // another person saves the value (its version goes up) just before this change saves it again
          db.sqlUpdate("update fh_env_feature_strategy set version = version + 1 where id = :id")
            .setParameter("id", fv.id).execute()
          internalFeatureApi.saveFeatureValue(fv, forceUpdate)
        }
      }
      def racingApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, valueChangedElsewhere,
        featureMessagingPublisher)
    when:
      racingApi.updateApplicationFeature(app.id, copyOf(feature).key(key + "_FIONA"), false, orm, Opts.empty())
    then:
      thrown(OptimisticLockingException)
      0 * featureMessagingPublisher.publish(_, _)
  }

  def "the history can be asked for by a key the feature had before it was renamed"() {
    given: "a feature whose key has changed"
      def key = "KORNAPHAT_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def newKey = "SIRILAK_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
      def feature = createBooleanFeature(key)
      appApi.updateApplicationFeature(app.id, copyOf(feature).key(newKey), false, orm, Opts.empty())
    when:
      def byOldKey = historyApi.listHistory(app.id, [productionId], [], [key], [], 100, 0, false)
      def byNewKey = historyApi.listHistory(app.id, [productionId], [], [newKey], [], 100, 0, false)
    then: "the old key finds the versions recorded under it, and the current key finds them all"
      byOldKey.items*.featureId == [feature.id]
      byOldKey.items[0].history*.key == [key]
      byNewKey.items[0].history*.key == [key, newKey]
  }
}
