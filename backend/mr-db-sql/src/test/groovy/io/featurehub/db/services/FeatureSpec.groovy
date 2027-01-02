package io.featurehub.db.services

import io.ebean.DB
import cd.connect.app.config.ThreadLocalConfigurationSource
import groovy.transform.NamedParam
import groovy.transform.NamedVariant
import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.encryption.SymmetricEncrypter
import io.featurehub.encryption.SymmetricEncrypterImpl
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.encryption.WebhookEncryptionServiceImpl
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.ApplicationFeatureValues
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreateServiceAccount
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.FeatureEnvironment
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.ServiceAccountPermission
import io.featurehub.mr.model.SortOrder
import io.featurehub.mr.model.UpdateGroup
import org.apache.commons.lang3.RandomStringUtils

class FeatureSpec extends Base2Spec {
  PersonSqlApi personSqlApi
  DbPortfolio portfolio1
  DbApplication app1
  DbApplication app2
  ApplicationSqlApi appApi
  FeatureSqlApi featureSqlApi
  EnvironmentSqlApi environmentSqlApi
  ServiceAccountSqlApi serviceAccountSqlApi
  UUID envIdApp1
  UUID appId
  UUID app2Id
  Person averageIrinaNotPortfolioMember
  Person averageJoeMemberOfPortfolio1
  Person portfolioAdminOfPortfolio1
  Group groupInPortfolio1
  Group adminGroupInPortfolio1
  RolloutStrategyValidator rsv
  CacheSourceFeatureGroupApi mockCacheSourceFeatureGroupApi
  WebhookEncryptionService webhookEncryptionService
  SymmetricEncrypter symmetricEncyrpter
  UpdateFeatureApi updateFeatureApi
  CacheSource cacheSource


  def setup() {
    db.currentTransaction().commitAndContinue()
    cacheSource = Mock()
    personSqlApi = new PersonSqlApi(db, convertUtils, archiveStrategy, Mock(InternalGroupSqlApi))
    serviceAccountSqlApi = new ServiceAccountSqlApi(convertUtils, cacheSource, archiveStrategy, personSqlApi)

    rsv = Mock(RolloutStrategyValidator)
    rsv.validateStrategies(_, _, _) >> new RolloutStrategyValidator.ValidationFailure()
    rsv.validateStrategies(_, _, _, _, _) >> new RolloutStrategyValidator.ValidationFailure()

    //  these ones generally assume auditing will be off
    ThreadLocalConfigurationSource.createContext(['auditing.enable': 'false'])
    // the feature values of an environment ask for what feature groups give them, and the real one always answers
    mockCacheSourceFeatureGroupApi = Mock() {
      collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
    }
    updateFeatureApi = new UpdateFeatureApiImpl(convertUtils, cacheSource, featureMessagingPublisher)
    featureSqlApi = new FeatureSqlApi(convertUtils, rsv, mockCacheSourceFeatureGroupApi, updateFeatureApi)
    appApi = new ApplicationSqlApi( convertUtils, cacheSource, archiveStrategy, internalFeatureApi)

    // now set up the environments we need
    portfolio1 = new DbPortfolio.Builder().name("p1-app-feature" + RandomStringUtils.randomAlphabetic(8) ).whoCreated(dbSuperPerson).organization(new QDbOrganization().findOne()).build()
    db.save(portfolio1)
    app1 = new DbApplication.Builder().whoCreated(dbSuperPerson).portfolio(portfolio1).name(ranName()).build()
    db.save(app1)
    appId = app1.id
    app2 = new DbApplication.Builder().whoCreated(dbSuperPerson).portfolio(portfolio1).name(ranName()).build()
    db.save(app2)
    app2Id = app2.id

    db.currentTransaction().commitAndContinue()

    symmetricEncyrpter = new SymmetricEncrypterImpl("password")
    webhookEncryptionService = new WebhookEncryptionServiceImpl(symmetricEncyrpter)
    environmentSqlApi = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, internalFeatureApi, webhookEncryptionService)
    envIdApp1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("feature-app-1-env-1"), appId, superPerson).id

    def averageJoe = new DbPerson.Builder().email(ranName() + "averagejoe-fvs@featurehub.io").name("Average Joe").build()
    db.save(averageJoe)
    averageJoeMemberOfPortfolio1 = convertUtils.toPerson(averageJoe)
    groupInPortfolio1 = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("fsspec-1-p1"), superPerson)
    groupSqlApi.addPersonsToGroup(groupInPortfolio1.id, [averageJoeMemberOfPortfolio1.id.id], superuser,Opts.empty())

    def averageIrina = new DbPerson.Builder().email(ranName() +"averageirina@featurehub.io").name("Average Irina").build()
    db.save(averageIrina)
    averageIrinaNotPortfolioMember = convertUtils.toPerson(averageIrina)

    def portfolioAdmin = new DbPerson.Builder().email(ranName() +"pee-admin-fvs@featurehub.io").name(ranName()).build()
    db.save(portfolioAdmin)
    portfolioAdminOfPortfolio1 = convertUtils.toPerson(portfolioAdmin)

    adminGroupInPortfolio1 = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().admin(true).name(ranName()), superPerson)
    groupSqlApi.addPersonsToGroup(adminGroupInPortfolio1.id, [portfolioAdminOfPortfolio1.id.id], superuser,Opts.empty())

    if (db.currentTransaction() != null && db.currentTransaction().active) {
      db.currentTransaction().commit()
    }
  }

  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
  }

  @NamedVariant
  ApplicationFeatureValues findAllFeatureAndFeatureValuesForEnvironmentsByApplication(UUID appId, Person current,
                                                                 @NamedParam Opts opts = Opts.empty(),
  @NamedParam String filter = null,
  @NamedParam Integer maxFeatures = 1000,
  @NamedParam Integer startingPage = 0,
  @NamedParam List<FeatureValueType> featureValueTypes = null,
  @NamedParam SortOrder sortOrder = SortOrder.ASC,
  @NamedParam List<UUID> environmentIds = null,
  @NamedParam List<UUID> featureFilter = null) {
    return featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(appId, current, filter, maxFeatures, startingPage,
      featureValueTypes, sortOrder, environmentIds, featureFilter, opts)
  }

  def "when i save a new feature in an application i receive it back as part of the list"() {
    given: "i create a new feature"
      Map<UUID, Long> envBeforeFeatures = appApi.getApplication(appId, Opts.opts(FillOpts.Environments)).environments.collectEntries({ [it.id, it.version]})
      def features = appApi.createApplicationFeature(appId,
        new CreateFeature().description("x").description("x")
          .key("FEATURE_ONE").name("The neo feature").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    when:
      def foundFeatures = appApi.getApplicationFeatures(appId, Opts.empty())
    and: "i get the version after addition"
    Map<UUID, Long> envAfterFeatures = appApi.getApplication(appId, Opts.opts(FillOpts.Environments)).environments.collectEntries({ [it.id, it.version]})
    then:
      envAfterFeatures == envBeforeFeatures.collectEntries { id, version -> [id, version + 1] }
      features.find({ it -> it.key == 'FEATURE_ONE'}) != null
      foundFeatures.find({ it -> it.key == 'FEATURE_ONE'}) != null
      appApi.getApplicationSummary(appId).featureCount == 1
  }

  def "i can't create an application feature with the same name in the same application"() {
    when:
      appApi.createApplicationFeature(appId, new CreateFeature().description("x").key("FEATURE_TWO").name("The duo feature").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(appId, new CreateFeature().description("x").key("FEATURE_TWO").name("The duo feature").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    then:
      thrown ApplicationApi.DuplicateFeatureException
  }

  def "i can create the same named feature toggle in two different applications"() {
    when:
      def app1Features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("x").key("FEATURE_THREE").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      def app2Features = appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name("y").key("FEATURE_THREE").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    then:
      app1Features.find({it -> it.key == 'FEATURE_THREE'}) != null
      app2Features.find({it -> it.key == 'FEATURE_THREE'}) != null
  }

//  def "if i try and update without passing the version i am updating, i will get a optimistic locking exception"() {
//    when:
//      def feat = appApi.createApplicationFeature(appId, new CreateFeature().description("x")
//        .name('x').key("FEATURE_UPD_LOCKX").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
//      appApi.updateApplicationFeature(appId, "FEATURE_UPD_LOCKX", new Feature().key("FEATURE_UPD_LOCKX"), Opts.empty())
//    then:
//      thrown OptimisticLockingException
//  }

  def "i can update an existing feature toggle to a new name"() {
    when:
      def app1Features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("x").key("FEATURE_UPD1").valueType(FeatureValueType.NUMBER), superPerson, Opts.empty())
      def feature = app1Features.find({it -> it.key == 'FEATURE_UPD1'}).copy()
      def updatedFeatures = appApi.updateApplicationFeature(appId, "FEATURE_UPD1",
        feature.name("Drunks trying to be Quiet").alias("ssssshhhh"), false, superPerson, Opts.empty())
    then:
      app1Features.find({it -> it.key == 'FEATURE_UPD1'}).alias == null
      updatedFeatures.find({it -> it.key == 'FEATURE_UPD1'}).alias == 'ssssshhhh'
      updatedFeatures.find({it -> it.key == 'FEATURE_UPD1'}).name == 'Drunks trying to be Quiet'
  }


  def "i cannot delete a non existent feature"() {
    when: "i try and delete a feature that doesn't exist"
      def result = appApi.deleteApplicationFeature(appId, 'FRED')
    then:
      result == null
  }

  def "i can delete an existing feature"() {
    given: "i have a feature"
      def key = 'LING_GE'
      def features = appApi.createApplicationFeature(appId, new CreateFeature()
        .description("x")
        .name("x")
        .key(key).valueType(FeatureValueType.NUMBER), superPerson, Opts.empty())
    and: "i get the env version numbers before the delete"
      def environments = appApi.getApplication(appId, Opts.opts(FillOpts.Environments)).environments
      Map<UUID, Long> envBeforeDelete = environments.collectEntries({ [it.id, it.version]})
    when: "i set the value of the feature value in each environment"
      def pers = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
      def counter = 1
      def featureValuesSaved = []
      DB.beginTransaction()
      environments.each { env ->
        featureValuesSaved.add(featureSqlApi.createFeatureValueForEnvironment(env.id, key, new FeatureValue().value(counter).version(-1).locked(false), pers))
        counter ++
      }
      DB.currentTransaction()?.commit()
    then:
      featureValuesSaved.findAll({it != null}).size() == environments.size()
    when: "then i delete it"
      def deletedList = appApi.deleteApplicationFeature(appId, key)
      def getList = appApi.getApplicationFeatures(appId, Opts.empty())
      def fullList = appApi.getApplicationFeatures(appId, Opts.opts(FillOpts.Archived))
    and: "get the env version numbers after the delete"
      Map<UUID, Long> envAfterDelete = appApi.getApplication(appId, Opts.opts(FillOpts.Environments)).environments.collectEntries({ [it.id, it.version]})
    then: "env versions should have bumped to force republishing envs"
      envAfterDelete == envBeforeDelete.collectEntries { id, version -> [id, version + 1] }
    and: "the feature should be deleted"
      features.find({it.key  == key}) != null
      deletedList == getList
      getList.find({it.key  == key}) == null
    and: "but should still be in the full list which includes archived items"
      fullList.find( { it.key == key }).whenArchived != null
    when: "i ask for feature values for the delete key without asking for archived versions"
      List<FeatureValue> found = featureSqlApi.getAllFeatureValuesForEnvironment(envIdApp1, false, Opts.empty()).featureValues.findAll({ fv -> fv.key == key})
    then: "i should get nothing"
      found.size() == 0
    when: "i ask again but including archived"
      def envDetails = featureSqlApi.getAllFeatureValuesForEnvironment(envIdApp1, true, Opts.opts(FillOpts.Archived))
    then: "i should get a feature value"
      envDetails.featureValues.findAll({ fv -> fv.key == key}).size() == 1
      envDetails.features.find({ it.key == key }).whenArchived != null
    when: "i ask for all features for an application including archived ones I will get the deleted feature and its values"
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
      def fullDetails = findAllFeatureAndFeatureValuesForEnvironmentsByApplication(appId, superPerson, opts: Opts.opts(FillOpts.Archived))
      def archivedValues = environments.collect { e ->
        fullDetails.environments.find({ env -> env.environmentId == e.id }).features.find({ f -> f.key == key }).value
      }
    then:
      fullDetails.features.find({it.key == key}) != null
      archivedValues == (1..environments.size()).toList()
    when: "i undelete the application feature, the feature values are restored"
      def allFeatures = appApi.getApplicationFeatures(appId, Opts.opts(FillOpts.Archived))
      def deletedFeature = allFeatures.find({ it.key == key })
      def activeFeatures = appApi.updateApplicationFeature(appId, deletedFeature, true, superPerson, Opts.empty())
    then:
      activeFeatures.find({ it.key == key }).whenArchived == null
  }

  def "i can set and retrieve meta-data on a feature"() {
    when: "i create the feature with meta-data"
      def features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("m-people").key("m-people").metaData("yaml:").valueType(FeatureValueType.NUMBER), superPerson,
          Opts.opts(FillOpts.MetaData))
    then:
      features[0].metaData == 'yaml:'
      appApi.getApplicationFeatures(appId, Opts.opts(FillOpts.MetaData))[0].metaData == "yaml:"
  }

  def "i can set and retrieve a description on a feature"() {
    when: "i create the feature with meta-data"
      def features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("m-people")
        .valueType(FeatureValueType.NUMBER)
        .key("m-people").description("the voice"), superPerson, Opts.empty())
    then:
      features[0].description == 'the voice'
      appApi.getApplicationFeatures(appId, Opts.empty())[0].description == 'the voice'
  }

  def "if a description on a feature is null, i can update it"() {
    when: "i create the feature without description"
      def features = appApi.createApplicationFeature(appId, new CreateFeature().description("x")
        .valueType(FeatureValueType.NUMBER)
        .name("m-people").key("m-people"), superPerson, Opts.empty())
    then:
      appApi.updateApplicationFeature(appId, features[0].key, features[0].description("new desc"), false, superPerson, Opts.empty())[0].description == 'new desc'
  }

  def "if a metadata on a feature is null, i can update it"() {
    when: "i create the feature without meta-data"
      def features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("m-people")
        .valueType(FeatureValueType.NUMBER)
        .key("m-people"), superPerson, Opts.empty())
    then:
      appApi.updateApplicationFeature(appId, features[0].key, features[0].metaData("new data"), false, superPerson, Opts.opts(FillOpts.MetaData))[0].metaData == 'new data'
  }

  def "i can use basic crud for feature values for an application"() {
    given: "i have a feature"
      String k = "FEATURE_FV1"
      def features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("x").key(k).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      def pers = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
    when: "i set the feature value"
      def f = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty())
      // it already exists, so we have  to unlock it
      f = featureSqlApi.updateFeatureValueForEnvironment(envIdApp1, k, f.locked(false), pers)
      assert(!f.locked && !f.value);
      def f2 = featureSqlApi.updateFeatureValueForEnvironment(envIdApp1, k, f.value(true).locked(true), pers)
      assert(f2.value && f2.locked);
    and: "i get the FV"
      def env1Features = featureSqlApi.getAllFeatureValuesForEnvironment(envIdApp1, true, Opts.empty())
      def fvEnv1 = env1Features.featureValues
    then:
      fvEnv1.find({it.key == "FEATURE_FV1"})
      fvEnv1.find({it.key == "FEATURE_FV1"}).value
      fvEnv1.find({it.key == "FEATURE_FV1"}).locked
      env1Features.features.size() == 1
      env1Features.features[0].key == 'FEATURE_FV1'
    when: "i update the feature value"
      def fv = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty())
      fv.valueBoolean(false) // provided but will be ignored
      fv.value("string val")
      fv.locked(false)
      featureSqlApi.updateFeatureValueForEnvironment(envIdApp1, k, fv, pers)
      def fv2 = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty())
    then:
      !fv2.locked
      !fv2.value
  }

  def "if i only have unlock permission i cannot lock or change a feature value"() {
    given: "i have a feature"
      String k = "FEATURE_FV_UNLOCK1"
      def features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("x").key(k).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      def pers = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
    when: "i set the feature value"
      def f = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty());
    // unlock it so we can change it in  the next step
      f = featureSqlApi.updateFeatureValueForEnvironment(envIdApp1, k, f.locked(false), pers)
      featureSqlApi.updateFeatureValueForEnvironment(envIdApp1, k, f.value(true).locked(true), pers)
    and: "i update the feature value as unlock permission only"
      def fv = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty())
      fv.locked(false)
      featureSqlApi.updateFeatureValueForEnvironment(envIdApp1, k, fv, new PersonFeaturePermission(superPerson, [RoleType.UNLOCK] as Set<RoleType>))
      def fv2 = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty())
    then:
      !fv2.locked
      fv2.value // my permission was unlock only, so i can't change its value
  }

  def "if i only have unlock permission i get an exception if i try and lock"() {
    given: "i have a feature"
      String k = "FEATURE_FV_UNLOCK2"
      def features = appApi.createApplicationFeature(appId, new CreateFeature().description("x").name("x").key(k).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      def pers = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
    when: "i set the feature value"
      def f = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty());
      featureSqlApi.createFeatureValueForEnvironment(envIdApp1, k, f.value(false).locked(false), pers)
    and: "i update the feature value as unlock permission only"
      def fv = featureSqlApi.getFeatureValueForEnvironment(envIdApp1, k, Opts.empty())
      fv.value(false)
      fv.locked(true)
      featureSqlApi.updateFeatureValueForEnvironment(envIdApp1, k, fv, new PersonFeaturePermission(superPerson, [RoleType.UNLOCK] as Set<RoleType>))
    then:
      thrown(FeatureApi.NoAppropriateRole)
  }

  def 'boolean features cannot be removed when a update all feature values for environment happens'() {
    given: "i have a list of features"
      String[] names = ['FEATURE_FBU_1', 'FEATURE_FBU_2', 'FEATURE_FBU_3', 'FEATURE_FBU_4', 'FEATURE_FBU_5']
      names.each { k -> appApi.createApplicationFeature(appId, new CreateFeature().description("x").name(k).key(k).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty()) }
      def pers = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
    when: "i get all the features"
      List<FeatureValue> found = featureSqlApi.getAllFeatureValuesForEnvironment(envIdApp1, false, Opts.empty()).featureValues.findAll({ fv -> fv.key.startsWith('FEATURE_FBU')})
    and: "remove update none"
      List<FeatureValue> remaining = featureSqlApi.updateAllFeatureValuesForEnvironment(envIdApp1, [], pers, Opts.empty())
    then:
      found.findAll({ fv -> fv.key.startsWith('FEATURE_FBU')}).size() == 5
      remaining.findAll({ fv -> fv.key.startsWith('FEATURE_FBU')}).size() == 5
  }

  def "i can block update a bunch of features for an environment"() {
    given: "i have a list of features"
      String[] names = ['FEATURE_FVU_1', 'FEATURE_FVU_2', 'FEATURE_FVU_3', 'FEATURE_FVU_4', 'FEATURE_FVU_5']
      names.each { k -> appApi.createApplicationFeature(appId, new CreateFeature().description("x").name(k).key(k).valueType(FeatureValueType.STRING), superPerson, Opts.empty()) }
      def pers = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
    when: "i set two of those values"
      def updatesForCreate = [new FeatureValue().key('FEATURE_FVU_1').retired(false).value('z').locked(true),
                              new FeatureValue().key( 'FEATURE_FVU_2').value('h1').retired(false).locked(true)]
      featureSqlApi.updateAllFeatureValuesForEnvironment(envIdApp1, updatesForCreate, pers, Opts.empty())
    and:
      List<FeatureValue> found = featureSqlApi.getAllFeatureValuesForEnvironment(envIdApp1, false, Opts.empty()).featureValues.findAll({ fv -> fv.key.startsWith('FEATURE_FVU')})
    and:
      def updating = new ArrayList<>(found.findAll({k -> k.key == 'FEATURE_FVU_1'}).collect({it.copy().locked(false).valueString('z')}))
//      updating.add(found.find({it.key == 'FEATURE_FVU_3'}).value(true).locked(true))
//      updating.add(found.find({it.key == 'FEATURE_FVU_4'}).value(true).locked(true))
      updating.addAll([new FeatureValue().key('FEATURE_FVU_3').value('h2').locked(true),
                       new FeatureValue().key('FEATURE_FVU_4').value('h3').locked(true)])
      featureSqlApi.updateAllFeatureValuesForEnvironment(envIdApp1, updating, pers, Opts.empty())
      def foundUpdating = featureSqlApi.getAllFeatureValuesForEnvironment(envIdApp1, false, Opts.empty()).featureValues.findAll({ fv -> fv.key.startsWith('FEATURE_FVU')})
    then:
      // every feature has a value from the start, whether or not it has been set
      found.size() == 5
      found.findAll { it.version > 1 }*.key.sort() == ['FEATURE_FVU_1', 'FEATURE_FVU_2']
      foundUpdating.size() == 5
      !foundUpdating.find({fv -> fv.key == 'FEATURE_FVU_1'}).locked
      foundUpdating.find({fv -> fv.key == 'FEATURE_FVU_1'}).value == 'z'
      foundUpdating.find({fv -> fv.key == 'FEATURE_FVU_3'}).value == 'h2'
      foundUpdating.find({fv -> fv.key == 'FEATURE_FVU_4'}).value == 'h3'
      foundUpdating.find({fv -> fv.key == 'FEATURE_FVU_2'}).value == 'h1'
      foundUpdating.find({fv -> fv.key == 'FEATURE_FVU_4'}).locked
      foundUpdating.find({fv -> fv.key == 'FEATURE_FVU_3'}).locked
  }

  def "as admin i can filter what features I want for an application"() {
    given: "i create 1 environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("production"), app2Id, superPerson)
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
    and: "i create some features"
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('Some description').key('FEATURE_IRINA').description('Some description').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('Some description').key('FEATURE_RICHARD').description('Some description').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('not desc').key('FEATURE_VIDYA').description('not desc').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('not').key('FEATURE_ALEX').description('not').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    when: "i request application features for 'desc'"
      ApplicationFeatureValues withDesc = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, 'desc', null, null, null, null, [], [], Opts.empty())
    then:
      withDesc.features.size() == 3
      withDesc.environments[0].features.size() == 3
    when: 'application features with null'
      ApplicationFeatureValues withNull = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, null, null, null, null, null, [], [], Opts.empty())
    then:
      withNull.features.size() == 4
      withNull.environments[0].features.size() == 4
    when: 'with not'
      ApplicationFeatureValues withNot = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, 'not', null, null, null, null, [], [], Opts.empty())
    then:
      withNot.features.size() == 2
      withNot.environments[0].features.size() == 2
    when: 'with description'
      ApplicationFeatureValues withDescription = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, 'description', null, null, null, null, [], [], Opts.empty())
    then:
      withDescription.features.size() == 2
      withDescription.environments[0].features.size() == 2
    when: 'with IRINA'
      ApplicationFeatureValues withIrina = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, 'IRINA', null, null, null, null, [], [], Opts.empty())
    then:
      withIrina.features.size() == 1
      withIrina.environments[0].features.size() == 1
  }

  // the features themselves are irrespective of access, a superuser and a user with access gets the same structure of keys
  def "i should be able to paginate through the results"() {
    given: "i create 1 environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("production"), app2Id, superPerson)
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
    and: "i create some features"
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('FEATURE_IRINA').key('FEATURE_IRINA').description('Some description').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('FEATURE_RICHARD').key('FEATURE_RICHARD').description('description2').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('FEATURE_VIDYA').key('FEATURE_VIDYA').description('not desc').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('FEATURE_ALEX').key('FEATURE_ALEX').description('not').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    when: "i request pages of 2"
      def pageOne = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, null,
              1, 0, null, null, [], [], Opts.empty())
      def pageTwo = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, null,
              1, 1, null, null, [], [], Opts.empty())
      def pageOneReverse = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, null,
              1, 0, null, SortOrder.DESC, [], [], Opts.empty())
    and: "i request only number features"
      def onlyNumber = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, null,
              null, null, [FeatureValueType.NUMBER], null, [], [], Opts.empty())
    and: "i request number and boolean features"
      def numAndBool = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, null,
              null, null, [FeatureValueType.NUMBER, FeatureValueType.BOOLEAN], null, [], [], Opts.empty())
    then:
      pageOne.maxFeatures == 4
      pageOne.features.size() == 1
      pageOne.features[0].name == 'FEATURE_ALEX'
      pageTwo.maxFeatures == 4
      pageTwo.features.size() == 1
      pageTwo.features[0].name == 'FEATURE_IRINA'
      pageOneReverse.maxFeatures == 4
      pageOneReverse.features.size() == 1
      pageOneReverse.features[0].name == 'FEATURE_VIDYA'
      onlyNumber.maxFeatures == 0
      onlyNumber.features.size() == 0
      numAndBool.maxFeatures == 4
      numAndBool.features.size() == 4
  }

  def "as a user who has no access to the portfolio, i cannot see any features"() {
    given: "i create 1 environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("production"), app2Id, superPerson)
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
    and: "i create some features"
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('FEATURE_IRINA').key('FEATURE_IRINA').description('Some description').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    when: 'application features with null'
      ApplicationFeatureValues withNull = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageIrinaNotPortfolioMember, null, null, null, null, null, null, [], Opts.empty())
    then:
      withNull == null
  }

  def "as a user who has access to a group but not this application, i cannot see any features"() {
    given: "i create 1 environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("production"), app2Id, superPerson)
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
    and: "i create some features"
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('FEATURE_IRINA').key('FEATURE_IRINA').description('Some description').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    when: 'application features with null filter'
      ApplicationFeatureValues withNull = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1, null, null, null, null, null, null, [], Opts.empty())
    then:
      withNull == null
  }

  def "someone with only an application role sees the features, and no environments or values"() {
    given: "a feature, with a value in an environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("production"), app2Id, superPerson)
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
      def key = "CHAR_SIU_" + ranName()
      appApi.createApplicationFeature(app2Id, new CreateFeature().name(key).key(key).description("x").valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    and: "ling, in a group that can only edit the application's strategies"
      def ling = new DbPerson.Builder().email(ranName() + "-ling@featurehub.io").name("Ling").build()
      db.save(ling)
      def person = convertUtils.toPerson(ling)
      def group = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("strategists-" + ranName()), superPerson)
      groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group.version).applicationRoles([
        new io.featurehub.mr.model.ApplicationGroupRole().applicationId(app2Id).roles([ApplicationRoleType.APP_STRATEGY_EDIT])]),
        null, true, true, superuser, Opts.empty())
      groupSqlApi.addPersonsToGroup(group.id, [person.id.id], superuser, Opts.empty())
    when:
      def all = findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, person)
    then:
      all.features*.key.contains(key)
      all.maxFeatures == all.features.size()
      all.environments.isEmpty()
    and: "asking for an environment they have no permission in doesn't show it"
      featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, person, null, null, null, null, null,
        [env1.id], [], Opts.empty()).environments.isEmpty()
    and: "nor is another application of the portfolio shown to them"
      findAllFeatureAndFeatureValuesForEnvironmentsByApplication(appId, person) == null
    when: "the group is deleted"
      groupSqlApi.deleteGroup(group.id)
    then:
      findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, person) == null
  }

  def "an application permission with no roles in it doesn't show the application's features"() {
    given: "ling, in a group that can only edit the application's strategies"
      def ling = new DbPerson.Builder().email(ranName() + "-ling@featurehub.io").name("Ling").build()
      db.save(ling)
      def person = convertUtils.toPerson(ling)
      def group = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("roleless-" + ranName()), superPerson)
      groupSqlApi.addPersonsToGroup(group.id, [person.id.id], superuser, Opts.empty())
      def setRoles = { List<ApplicationRoleType> roles ->
        groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version)
          .applicationRoles([new io.featurehub.mr.model.ApplicationGroupRole().applicationId(app2Id).roles(roles)]),
          null, true, true, superuser, Opts.empty())
      }
      setRoles([ApplicationRoleType.APP_STRATEGY_EDIT])
    expect:
      findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, person) != null
    when: "every role is taken out of it"
      setRoles([])
    then:
      findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, person) == null
  }

  def "i have access to the environment but there are no features, so i should see that"() {
    given: "i create 1 environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("production"), app2Id, superPerson)
    and: "i allow average joe access to access the environment"
      Group g1 = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("app2-f1-test"), superPerson)
      g1 = groupSqlApi.addPersonsToGroup(g1.id, [averageJoeMemberOfPortfolio1.id.id], superuser,Opts.empty())
      groupSqlApi.updateGroup(g1.id, new UpdateGroup().version(g1.version)
        .environmentRoles([new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK]).environmentId(env1.id)]),
        null, false, true, superuser, Opts.empty());
    when: 'application features with null filter'
      ApplicationFeatureValues withNull = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1,
        null, null, null, null, null, null, [], Opts.empty())
    then:
      1 * mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures([env1.id], _) >> []
      withNull.environments.size() == 1
      withNull.environments[0].features.isEmpty()
      withNull.environments[0].priorEnvironmentId == null
      withNull.environments[0].roles.toSet() == [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK].toSet()
      withNull.features.isEmpty()
  }

  def "as a group user in an application, i can filter for features i want in an application"() {
    given: "i create 1 environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("production"), app2Id, superPerson)
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
    and: "i create some features"
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('Some description').key('FEATURE_IRINA').description('Some description').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('description2').key('FEATURE_RICHARD').description('description2').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('not desc').key('FEATURE_VIDYA').description('not desc').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name('not').key('FEATURE_ALEX').description('not').valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    and: "i allow average joe access to access the environment"
      Group g1 = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("app2-f1-test"), superPerson)
      g1 = groupSqlApi.addPersonsToGroup(g1.id, [averageJoeMemberOfPortfolio1.id.id], superuser,Opts.empty())
      groupSqlApi.updateGroup(g1.id, new UpdateGroup().version(g1.version).environmentRoles([
        new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK]).environmentId(env1.id),
      ]), null, false, true, superuser, Opts.empty());
    when: "i request application features for 'desc'"
      ApplicationFeatureValues withDesc = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1, 'desc', null, null, null, null, null, [], Opts.empty())
    and: 'application features with null'
      ApplicationFeatureValues withNull = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1, null, null, null, null, null, null, [], Opts.empty())
    and: 'with not'
      ApplicationFeatureValues withNot = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1, 'not', null, null, null, null, null, [], Opts.empty())
    and: 'with description'
      ApplicationFeatureValues withDescription = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1, 'description', null, null, null, null, null, [], Opts.empty())
    and: 'with IRINA'
      ApplicationFeatureValues withIrina = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1, 'IRINA', null, null, null, null, null, [], Opts.empty())
    then:
      withDesc.features.size() == 3
      withDesc.environments[0].features.size() == 3
      withNull.features.size() == 4
      withNull.environments[0].features.size() == 4
      withNot.features.size() == 2
      withNot.environments[0].features.size() == 2
      withDescription.features.size() == 2
      withDescription.environments[0].features.size() == 2
      withIrina.features.size() == 1
      withIrina.environments[0].features.size() == 1
  }

  def "i can block update a bunch of feature values for an application"() {
    given: "i create 4 environments"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("app2-dev-f1"), app2Id, superPerson)
      def env2 = environmentSqlApi.create(new CreateEnvironment().description("x").name("app2-test-f1"), app2Id, superPerson)
      def env3 = environmentSqlApi.create(new CreateEnvironment().description("x").name("app2-staging-f1"), app2Id, superPerson)
      def env4 = environmentSqlApi.create(new CreateEnvironment().description("x").name("app2-production-f1"), app2Id, superPerson)
      mockCacheSourceFeatureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(_, _) >> []
    and: "i create a service account"
      def serviceA1 = serviceAccountSqlApi.create(portfolio1.id, superPerson,
        new CreateServiceAccount()
          .description("the dragon").name("wilbur")
          .permissions([new ServiceAccountPermission().environmentId(env1.id).permissions([RoleType.READ])]),
        Opts.empty())
    and: "i allow average joe access to two of the three environments"
      Group g1 = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("app2-f1-test"), superPerson)
      g1 = groupSqlApi.addPersonsToGroup(g1.id, [averageJoeMemberOfPortfolio1.id.id], superuser,Opts.empty())
      groupSqlApi.updateGroup(g1.id, new UpdateGroup().version(g1.version).environmentRoles([
        new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK]).environmentId(env1.id),
        new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE, RoleType.LOCK]).environmentId(env3.id),
        new EnvironmentGroupRole().roles([RoleType.READ]).environmentId(env2.id)
      ]), null, false, true, superuser, Opts.empty());
    and: "i create a feature value called FEATURE_BUNCH and unlock the feature in all branches"
      String k = 'FEATURE_BUNCH'
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name(k).key(k).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      def perm = new PersonFeaturePermission.Builder().roles([RoleType.UNLOCK] as Set<RoleType>).person(superPerson).appRoles([] as Set<ApplicationRoleType>).build()
      [env1.id, env2.id, env3.id, env4.id].each { envId ->
        featureSqlApi.updateFeatureValueForEnvironment(envId, k,
          featureSqlApi.getFeatureValueForEnvironment(envId, k, Opts.empty()).locked(false),
          perm)
      }
    when: "i update the feature value in environments 1 and 3 using average joe and then relock them"
      featureSqlApi.updateAllFeatureValuesByApplicationForKey(app2Id, k, [
        featureSqlApi.getFeatureValueForEnvironment(env1.id, k, Opts.empty()).value(true).locked(true),
        featureSqlApi.getFeatureValueForEnvironment(env3.id, k, Opts.empty()).value(null).locked(true),
      ], averageJoeMemberOfPortfolio1, Opts.empty())

    and: "i ask for irina's api"
      ApplicationFeatureValues afv = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, superPerson, null, null, null, null, null, null, [], Opts.empty())
      ApplicationFeatureValues afvAverageJoe = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, averageJoeMemberOfPortfolio1, null, null, null, null, null, null, [], Opts.empty())
      ApplicationFeatureValues afvPortfolioAdminOfPortfolio1 = featureSqlApi.findAllFeatureAndFeatureValuesForEnvironmentsByApplication(app2Id, portfolioAdminOfPortfolio1, null, null, null, null, null, null, [], Opts.empty())
    and:
      List<FeatureEnvironment> envs = featureSqlApi.getFeatureValuesForApplicationForKeyForPerson(app2Id, k, superPerson, Opts.empty())
    and:
      featureSqlApi.updateAllFeatureValuesByApplicationForKey(app2Id, k, [envs.find({ e -> e.featureValue?.environmentId == env1.id }).featureValue.copy().locked(false)], superPerson, Opts.empty())
    and:
      List<FeatureEnvironment> envs1 = featureSqlApi.getFeatureValuesForApplicationForKeyForPerson(app2Id, k, superPerson, Opts.empty())
      List<FeatureEnvironment> envsAverageJoe = featureSqlApi.getFeatureValuesForApplicationForKeyForPerson(app2Id, k, averageJoeMemberOfPortfolio1, Opts.empty())

        //
    then:
      envs.size() == 4
      envs.find({e -> e.environment.id == env1.id}).featureValue.locked
      envs.find({e -> e.environment.id == env1.id}).featureValue.value
      envs.find({e -> e.environment.id == env1.id}).serviceAccounts[0].id == serviceA1.id
      envs.find({e -> e.environment.id == env2.id}).featureValue != null // confirm this was unchanged
      envs.find({e -> e.environment.id == env3.id}).featureValue.locked
      envs.find({e -> e.environment.id == env3.id}).featureValue.value == false
      envs1.size() == 4
      envsAverageJoe.size() == 4
      envsAverageJoe.find({ FeatureEnvironment e -> e.environment.id == env4.id }).roles.size() == 0
      envsAverageJoe.find({ FeatureEnvironment e -> e.environment.id == env1.id }).roles.toSet() == [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK].toSet()
      envs1.find({e -> e.environment.id == env3.id}).featureValue != null
      !envs1.find({ e -> e.environment.id == env1.id }).featureValue.locked
      afv.features.find({it.key == k}).valueType == FeatureValueType.BOOLEAN
      afv.environments.size() == 4
      afv.environments.find({it.environmentName == 'app2-dev-f1'}).roles == Arrays.asList(RoleType.values())
      afv.environments.find({it.environmentName == 'app2-dev-f1'}).features[0].locked
      afv.environments.find({it.environmentName == 'app2-staging-f1'}).features[0].locked
      afv.environments.find({it.environmentName == 'app2-staging-f1'}).roles == Arrays.asList(RoleType.values())
      afv.environments.find({it.environmentName == 'app2-test-f1'}).roles == Arrays.asList(RoleType.values())
      afv.environments.find({it.environmentName == 'app2-test-f1'}).features.size() == 1
      afv.environments.find({it.environmentName == 'app2-production-f1'}).features.size() == 1
      afv.environments.find({it.environmentName == 'app2-production-f1'}).roles == Arrays.asList(RoleType.values()) // because superuser, otherwise would have no access
      // we only return the environments they actually have any roles in now
      afvAverageJoe.environments.size() == 3
      !afvAverageJoe.environments.find({it.environmentName == 'app2-dev-f1'}).roles.disjoint([RoleType.CHANGE_VALUE, RoleType.LOCK, RoleType.UNLOCK])
      afvAverageJoe.environments.find({it.environmentName == 'app2-production-f1'}) == null
    // portfolio admin can read in every environment
      afvPortfolioAdminOfPortfolio1.environments.size() == 4
      afvPortfolioAdminOfPortfolio1.environments.roles.each { it -> assert it == Arrays.asList(RoleType.values()) }
      afvPortfolioAdminOfPortfolio1.environments.find({it.environmentName == 'app2-dev-f1'}).features[0].locked
  }


  def "updates to custom rollout strategies are persisted as expected"() {
    setup:
      ThreadLocalConfigurationSource.createContext(['auditing.enable': 'true'])

      featureSqlApi = new FeatureSqlApi(convertUtils, rsv, mockCacheSourceFeatureGroupApi, updateFeatureApi)
    when: "i update the fv with the custom strategy"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("rstrat-test-env1"), app2Id, superPerson)
      def key = 'FEATURE_MISINTERPRET'
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name(key).key(key).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
      def strat = new RolloutStrategy().name('freddy').percentage(20).percentageAttributes(['company'])
        .value(Boolean.FALSE).attributes([
          new RolloutStrategyAttribute()
              .values(['ios'])
              .fieldName('platform')
              .conditional(RolloutStrategyAttributeConditional.EQUALS)
              .type(RolloutStrategyFieldType.STRING)
        ])
      fv.locked(false)
      fv.rolloutStrategies([strat])
      def perms = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
      def updated = featureSqlApi.updateFeatureValueForEnvironment(env1.id, key, fv, perms)
    and:
      def stored = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
    and:
      def deleted = appApi.deleteApplicationFeature(app2Id, key)
    then:
      stored.rolloutStrategies.size() == 1
      updated.rolloutStrategies.size() == 1
      stored.rolloutStrategies[0] == strat
    cleanup:
      ThreadLocalConfigurationSource.clearContext()
  }

  def "if a feature is locked the custom strategies will not update"() {
    given: "i create an environment (in app2)"
      ThreadLocalConfigurationSource.createContext(['auditing.enable': 'true'])
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("rstrat-test-env2").production(true), app2Id, superPerson)
    and: "i have a boolean feature (which will automatically create a feature value in each environment, locked in this production one)"
      def key = 'FEATURE_NOT_WHEN_LOCKED'
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name(key).key(key).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
    when: "i update the fv with the custom strategy"
      def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
      def strat = new RolloutStrategy().name('freddy').percentage(20).percentageAttributes(['company'])
        .value(Boolean.FALSE).attributes([
        new RolloutStrategyAttribute()
          .values(['ios'])
          .fieldName('platform')
          .conditional(RolloutStrategyAttributeConditional.EQUALS)
          .type(RolloutStrategyFieldType.STRING)
      ])
      fv.locked(true)
      fv.rolloutStrategies([strat])
      def perms = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
      def updated = featureSqlApi.updateFeatureValueForEnvironment(env1.id, key, fv, perms)
    and:
      def stored = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
    then:
      thrown(FeatureApi.LockedException)
  }

  def "a plain user in a group that has lock/unlock/read but not change is able to lock and unlock"() {
    given: "i have an environment"
      def env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("lock-unlock-env"), app2Id, superPerson)
    and: "i have a string feature (which will automatically create a feature value in each environment) - which has no feature value created"
      def key = 'FEATURE_LOCK_UNLOCK_NOT_CHANGE'
      appApi.createApplicationFeature(app2Id, new CreateFeature().description("x").name(key).key(key).valueType(FeatureValueType.STRING), superPerson, Opts.empty())
    and: "i have a person"
      def person = personSqlApi.createPerson("lockunlock@mailinator.com", "Locky McLockface", "password123", superuser, Opts.empty())
    and: "a group in the current portfolio"
      def group = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("lockunlock group"), superPerson)
    and: "i add permissions and members to the group"
      groupSqlApi.addPersonsToGroup(group.id, [person.id.id], superuser,Opts.empty())
      groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group.version).environmentRoles([
        new EnvironmentGroupRole().roles([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK]).environmentId(env1.id),
      ]), null, false, true, superuser, Opts.empty());
    when: "i try and unlock the feature with the person, it will let me"
      def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
      if (fv == null) {
        fv = new FeatureValue().environmentId(env1.id).key(key)
      }
      featureSqlApi.updateAllFeatureValuesByApplicationForKey(app2Id, key, [fv.locked(false).value("sausage")], person, Opts.empty())
    then:
      thrown(FeatureApi.NoAppropriateRole)
  }

  def "deleting a group takes away every kind of access it gave its members"() {
    given: "kornaphat, in a plain group that can change values in an environment and edit features"
      def kornaphat = new DbPerson.Builder().email(ranName() + "-kornaphat@featurehub.io").name("Kornaphat").build()
      db.save(kornaphat)
      def orm = convertUtils.toPerson(kornaphat)
      def ormId = orm.id.id
      def chago = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("chago-" + ranName()), superPerson)
      groupSqlApi.updateGroup(chago.id, new UpdateGroup().version(chago.version)
        .applicationRoles([new io.featurehub.mr.model.ApplicationGroupRole().applicationId(appId).roles([ApplicationRoleType.FEATURE_EDIT_AND_DELETE])])
        .environmentRoles([new EnvironmentGroupRole().environmentId(envIdApp1).roles([RoleType.READ, RoleType.CHANGE_VALUE])]),
        null, true, true, superuser, Opts.empty())
    and: "in another group that can edit portfolio strategies"
      def fwend = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("fwend-" + ranName()), superPerson)
      groupSqlApi.updateGroup(fwend.id, new UpdateGroup().version(fwend.version)
        .portfolioRoles([io.featurehub.mr.model.PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT] as Set),
        null, false, false, superuser, Opts.empty())
      groupSqlApi.addPersonsToGroup(chago.id, [ormId], superuser, Opts.empty())
      groupSqlApi.addPersonsToGroup(fwend.id, [ormId], superuser, Opts.empty())
    and: "a feature in the application"
      def key = "TOFU_" + ranName()
      appApi.createApplicationFeature(appId, new CreateFeature().key(key).name(key).valueType(FeatureValueType.BOOLEAN), superPerson, Opts.empty())
      def portfolioApi = new PortfolioSqlApi(db, convertUtils, archiveStrategy)
      def internalApplicationApi = new InternalApplicationSqlApi(convertUtils)
    expect: "the groups give them access"
      environmentSqlApi.personRoles(orm, envIdApp1).environmentRoles.contains(RoleType.CHANGE_VALUE)
      environmentSqlApi.personRoles(orm, envIdApp1).applicationRoles.contains(ApplicationRoleType.FEATURE_EDIT_AND_DELETE)
      appApi.personIsFeatureEditor(appId, ormId)
      !appApi.findApplicationPermissions(appId, ormId).applicationRoles.isEmpty()
      featureSqlApi.getFeatureValuesForApplicationForKeyForPerson(appId, key, orm, Opts.empty()).size() == 1
      environmentSqlApi.get(envIdApp1, Opts.empty(), orm) != null
      environmentSqlApi.search(appId, null, null, Opts.empty(), orm).find { it.id == envIdApp1 }
      appApi.findApplications(portfolio1.id, null, null, Opts.empty(), orm, false).find { it.id == appId }
      internalApplicationApi.findApplicationsUserCanAccess(portfolio1.id, ormId).findList().find { it.id == appId }
      portfolioApi.getPortfolio(portfolio1.id, Opts.empty(), ormId) != null
      groupSqlApi.isPersonMemberOfAnyPortfolioGroup(portfolio1.id, ormId)
      groupSqlApi.isPersonMemberOfPortfolioGroup(portfolio1.id, ormId)
      groupSqlApi.portfolioRoles(ormId, portfolio1.id).contains(io.featurehub.mr.model.PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT)
    when: "both groups are deleted"
      groupSqlApi.deleteGroup(chago.id)
      groupSqlApi.deleteGroup(fwend.id)
    then: "none of that access is left"
      environmentSqlApi.personRoles(orm, envIdApp1).environmentRoles.isEmpty()
      environmentSqlApi.personRoles(orm, envIdApp1).applicationRoles.isEmpty()
      !appApi.personIsFeatureEditor(appId, ormId)
      appApi.findApplicationPermissions(appId, ormId).applicationRoles.isEmpty()
      featureSqlApi.getFeatureValuesForApplicationForKeyForPerson(appId, key, orm, Opts.empty()).isEmpty()
      environmentSqlApi.get(envIdApp1, Opts.empty(), orm) == null
      !environmentSqlApi.search(appId, null, null, Opts.empty(), orm).find { it.id == envIdApp1 }
      !appApi.findApplications(portfolio1.id, null, null, Opts.empty(), orm, false).find { it.id == appId }
      !internalApplicationApi.findApplicationsUserCanAccess(portfolio1.id, ormId).findList().find { it.id == appId }
      portfolioApi.getPortfolio(portfolio1.id, Opts.empty(), ormId) == null
      !groupSqlApi.isPersonMemberOfAnyPortfolioGroup(portfolio1.id, ormId)
      !groupSqlApi.isPersonMemberOfPortfolioGroup(portfolio1.id, ormId)
      groupSqlApi.portfolioRoles(ormId, portfolio1.id).isEmpty()
  }
}
