package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.ebean.test.LoggedSql
import io.featurehub.db.api.FeatureGroupApi
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.Application
import io.featurehub.mr.model.ApplicationPermissions
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.EnvironmentPermission
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureGroupUpdate
import io.featurehub.mr.model.FeatureGroupUpdateFeature
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.SortOrder
import org.apache.commons.lang3.RandomStringUtils
import org.jetbrains.annotations.NotNull
import org.jetbrains.annotations.Nullable

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FeatureGroupSpec extends Base3Spec {
  FeatureGroupSqlApi fgApi
  ApplicationPermissions permsToEnv1
  CacheSource cacheSource
  FeatureMessagingPublisher featureMessagingPublisher
  InternalFeatureApi internalFeatureApi

  def setup() {
    cacheSource = Mock()
    featureMessagingPublisher = Mock()
    internalFeatureApi = new InternalFeatureSqlApi(convertUtils, cacheSource, featureMessagingPublisher)
    fgApi = new FeatureGroupSqlApi(convertUtils, cacheSource,
      internalFeatureApi, archiveStrategy, new CacheSourceFeatureGroupSqlApi(), featureMessagingPublisher)
    permsToEnv1 = new ApplicationPermissions().environments([new EnvironmentPermission().id(env1.id)])
  }


  @NotNull GroupRolloutStrategy sally() {
    return new GroupRolloutStrategy().name("sally").attributes([
      new RolloutStrategyAttribute().conditional(RolloutStrategyAttributeConditional.EQUALS)
        .fieldName("name").values(["mary"]).type(RolloutStrategyFieldType.STRING)
    ])
  }

  @NotNull Feature createFeature(FeatureValueType type = FeatureValueType.BOOLEAN) {
    def key = RandomStringUtils.secure().nextAlphabetic(10)

    return applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).description(key).key(key).valueType(type),
      superPerson, Opts.empty()).find { it.key == key }
  }

  static GroupRolloutStrategy regexStrategy(String name, String pattern) {
    return new GroupRolloutStrategy().name(name).attributes([
      new RolloutStrategyAttribute().conditional(RolloutStrategyAttributeConditional.REGEX)
        .fieldName("city").values([pattern]).type(RolloutStrategyFieldType.STRING)
    ])
  }

  /** gives the group's strategies without the checks, as ones saved before they existed */
  @CompileStatic
  static void saveStrategiesDirectly(UUID id, List<GroupRolloutStrategy> strategies) {
    def group = new QDbFeatureGroup().id.eq(id).findOne()
    group.strategies = strategies
    group.save()
  }

  def "reading feature groups isn't a select distinct, which Oracle refuses with their strategies in it"() {
    given: "an environment of its own, with a group that has a feature, and one that has none"
      def env = environmentSqlApi.create(new CreateEnvironment().description("isaan")
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson)
      def perms = new ApplicationPermissions().environments([new EnvironmentPermission().id(env.id)])
      def feature = createFeature()
      def withFeature = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("kwong pastry")
        .environmentId(env.id).strategies([sally()]).features([new FeatureGroupUpdateFeature().id(feature.id).value(true)]))
      def empty = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("tofu").environmentId(env.id)
        .strategies([sally()]))
      def strategies = new CacheSourceFeatureGroupSqlApi()
    when: "they are read each way there is"
      LoggedSql.start()
      def one = strategies.collectStrategiesFromGroupsForEnvironmentFeatures(env.id, [feature.id])
      def all = strategies.collectStrategiesFromGroupsForEnvironmentFeatures(env.id, [])
      def listed = fgApi.listGroups(app1.id, 20, null, 0, SortOrder.ASC, env.id, perms)
      def updated = fgApi.updateGroup(app1.id, superPerson,
        new FeatureGroupUpdate().id(empty.id).version(empty.version).name("char-siu"))
      def sql = LoggedSql.stop()
    then:
      one[feature.id]*.name == ["sally"]
      all[feature.id]*.name == ["sally"]
      listed.featureGroups*.id as Set == [withFeature.id, empty.id] as Set
      updated.name == "char-siu"
      sql.any { it.contains("t0.strategies") }
      sql.findAll { it.contains("t0.strategies") && it.split(" from ")[0].contains("distinct") } == []
    when: "the feature is archived"
      applicationSqlApi.deleteApplicationFeature(app1.id, feature.key)
    then: "the group with nothing else in it is left out, and the one with no features isn't"
      fgApi.listGroups(app1.id, 20, null, 0, SortOrder.ASC, env.id, perms).featureGroups*.id == [empty.id]
      strategies.collectStrategiesFromGroupsForEnvironmentFeatures(env.id, []) == [:]
  }

  def "a feature group's strategy with an unsafe regular expression is refused, unless the rule was saved with it"() {
    given: "an environment of its own, as other tests count the groups in env1"
      def env = environmentSqlApi.create(new CreateEnvironment().description("isaan")
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson)
    when: "a group is created with one"
      fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name(RandomStringUtils.secure().nextAlphabetic(10))
        .environmentId(env.id).strategies([regexStrategy("kwong", '^(ling|lingling)+$')]))
    then:
      thrown(RolloutStrategyValidator.UnsafeRegexException)
    when: "one was saved before the check"
      def created = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate()
        .name(RandomStringUtils.secure().nextAlphabetic(10)).environmentId(env.id)
        .strategies([regexStrategy("kwong", '^khon kaen$')]))
      def strategies = fgApi.getGroup(app1.id, created.id).strategies
      strategies[0].attributes[0].values = ['^(ling|lingling)+$']
      saveStrategiesDirectly(created.id, strategies)
    and: "it is updated with that pattern kept and a percentage added"
      strategies[0].percentage = 20
      def updated = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(created.id)
        .version(fgApi.getGroup(app1.id, created.id).version).strategies(strategies))
    then:
      updated.strategies[0].percentage == 20
      updated.strategies[0].attributes[0].values == ['^(ling|lingling)+$']
    when: "the pattern is copied into a new strategy"
      fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(created.id).version(updated.version)
        .strategies(updated.strategies + [regexStrategy("orm", '^(ling|lingling)+$')]))
    then:
      thrown(RolloutStrategyValidator.UnsafeRegexException)
  }

  @CompileStatic
  static DbEnvironment dbEnvironment(UUID id) { new QDbEnvironment().id.eq(id).findOne() }

  /** a feature that isn't a flag has no value in an environment until something gives it one */
  @CompileStatic
  static void lock(DbPerson person, Feature feature, DbEnvironment env, boolean locked) {
    def fv = new QDbFeatureValue().feature.id.eq(feature.id).environment.id.eq(env.id).findOne() ?:
      new DbFeatureValue(person, locked, new QDbApplicationFeature().id.eq(feature.id).findOne(), env, null)
    fv.locked = locked
    fv.save()
  }

  def "the value of a locked feature in a group can't be changed, but the rest of the group can"() {
    given: "a group in an environment of its own"
      def env = dbEnvironment(environmentSqlApi.create(new CreateEnvironment().description("khon kaen")
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson).id)
      def pastry = createFeature(FeatureValueType.STRING)
      def price = createFeature(FeatureValueType.NUMBER)
      def isOpen = createFeature()
      def topping = createFeature(FeatureValueType.STRING)
      def all = [pastry, price, isOpen, topping]
      [pastry, price, isOpen].each { lock(dbSuperPerson, it, env, true) }
      lock(dbSuperPerson, topping, env, false)
      def values = { Map<Feature, Object> changed -> all.collect {
        new FeatureGroupUpdateFeature().id(it.id).value(changed.containsKey(it) ? changed[it] :
          it == pastry ? "tofu" : it == price ? 2 : it == isOpen ? true : "char-siu") } }
      def created = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("kwong pastry").environmentId(env.id)
        .features(values([:])).strategies([sally()]))
      def update = { FeatureGroupUpdate to -> fgApi.updateGroup(app1.id, superPerson, to.id(created.id)
        .version(fgApi.getGroup(app1.id, created.id).version)) }
      def valueOf = { Feature f -> fgApi.getGroup(app1.id, created.id).features.find { it.id == f.id }.value }
    when: "locked values are changed, along with one that isn't locked"
      update(new FeatureGroupUpdate().name("omu&co").features(values([(pastry): "uni", (price): 3, (topping): "chago"])))
    then: "nothing is"
      def e = thrown(FeatureGroupApi.LockedFeatures)
      e.keys == [pastry.key, price.key].sort()
      valueOf(pastry) == "tofu"
      valueOf(price) == 2
      valueOf(topping) == "char-siu"
      fgApi.getGroup(app1.id, created.id).name == "kwong pastry"
    when: "a locked flag is"
      update(new FeatureGroupUpdate().features(values([(isOpen): false])))
    then:
      thrown(FeatureGroupApi.LockedFeatures)
    when: "the locked ones are sent as they were, with everything else changed"
      def strategy = fgApi.getGroup(app1.id, created.id).strategies[0].percentage(20)
      update(new FeatureGroupUpdate().name("omu&co").strategies([strategy]).features(values([(price): 2.0, (topping): "chago"])))
    then:
      valueOf(topping) == "chago"
      valueOf(price) == 2
      fgApi.getGroup(app1.id, created.id).name == "omu&co"
      fgApi.getGroup(app1.id, created.id).strategies[0].percentage == 20
    when: "a locked one is taken out"
      update(new FeatureGroupUpdate().features(values([(topping): "chago"]).findAll { it.id != isOpen.id }))
    then:
      fgApi.getGroup(app1.id, created.id).features*.id as Set == [pastry.id, price.id, topping.id] as Set
    when: "one is unlocked"
      lock(dbSuperPerson, pastry, env, false)
      update(new FeatureGroupUpdate().features(values([(pastry): "uni", (topping): "chago"]).findAll { it.id != isOpen.id }))
    then:
      valueOf(pastry) == "uni"
  }

  /**
   * waits until [there] is true of the thread, and says whether it was: false if the thread ended first, or it wasn't
   * seen to be in time
   */
  static boolean reaches(Thread thread, Closure<Boolean> there) {
    def deadline = System.currentTimeMillis() + 20000
    while (thread.state != Thread.State.TERMINATED && System.currentTimeMillis() < deadline) {
      if (there(thread)) return true
      Thread.sleep(1)
    }
    return false
  }

  def "a value made as a group is saved is only announced once the save is committed"() {
    given: "a group with a feature whose value in its environment is missing, and a feature to add that has none either"
      def env = dbEnvironment(environmentSqlApi.create(new CreateEnvironment().description("khon kaen")
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson).id)
      def pastry = createFeature(FeatureValueType.STRING)
      def topping = createFeature(FeatureValueType.STRING)
      def value = { Feature f, String to -> new FeatureGroupUpdateFeature().id(f.id).value(to) }
      def group = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("always wonder").environmentId(env.id)
        .features([value(pastry, "tofu")]).strategies([sally()]))
      [pastry, topping].collect { StaticQueries.fv(env.id, it.id) }.findAll().each { missing ->
        db.find(DbFeatureValueVersion).where().eq("id.id", missing.id).delete()
        db.find(DbFeatureValue).where().idEq(missing.id).delete()
      }
      def announced = []
      featureMessagingPublisher.publish(_, _) >> { FeatureMessagingParameter p, UUID org ->
        if (p.operation == FeatureMessagingOperation.CREATE) announced.add(p.featureValue.feature.id)
      }
      def save = { fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group.id).version(group.version)
        .features([value(pastry, "uni"), value(topping, "chago")])) }
    when: "the save is rolled back after it has made them"
      def before = null
      db.beginTransaction().withCloseable { tx ->
        save()
        before = announced.toList()
        tx.rollback()
      }
    then: "nothing says they were made, as they weren't"
      before == []
      announced == []
      StaticQueries.fv(env.id, pastry.id) == null
    when: "it is committed"
      save()
    then:
      announced as Set == [pastry.id, topping.id] as Set
      announced.size() == 2
  }

  def "a flag in a group with no value in the environment can be changed by the group, though the value made for it starts locked"() {
    given:
      def env = dbEnvironment(environmentSqlApi.create(new CreateEnvironment().description("isaan").production(true)
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson).id)
      def isOpen = createFeature()
      def value = { boolean to -> new FeatureGroupUpdateFeature().id(isOpen.id).value(to) }
      def group = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("abu chicken kwong").environmentId(env.id)
        .features([value(false)]).strategies([sally()]))
      def missing = StaticQueries.fv(env.id, isOpen.id)
      db.find(DbFeatureValueVersion).where().eq("id.id", missing.id).delete()
      db.find(DbFeatureValue).where().idEq(missing.id).delete()
    when: "nobody has locked it, and the group says it isn't"
      def before = fgApi.getGroup(app1.id, group.id)
      def saved = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group.id).version(before.version)
        .features([value(true)]))
    then: "the group's value for it is saved, and the value made for it is locked, as its production policy says"
      !before.features[0].locked
      saved.features[0].value == true
      StaticQueries.fv(env.id, isOpen.id).locked
    when: "the group changes it again"
      fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group.id).version(saved.version)
        .features([value(false)]))
    then: "it now has a locked value, which the group shows"
      saved.features[0].locked
      thrown(FeatureGroupApi.LockedFeatures)
  }

  def "a lock that is being made as a group is saved is waited for, and then holds"() {
    given:
      def env = dbEnvironment(environmentSqlApi.create(new CreateEnvironment().description("khon kaen")
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson).id)
      def pastry = createFeature(FeatureValueType.STRING)
      lock(dbSuperPerson, pastry, env, false)
      def value = { new FeatureGroupUpdateFeature().id(pastry.id).value(it) }
      def group = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("always wonder").environmentId(env.id)
        .features([value("tofu")]).strategies([sally()]))
      def locked = new CountDownLatch(1)
      def commit = new CountDownLatch(1)
      def locker = Thread.start {
        db.beginTransaction().withCloseable { tx ->
          lock(dbSuperPerson, pastry, env, true)
          tx.flush()
          locked.countDown()
          commit.await(30, TimeUnit.SECONDS)
          tx.commit()
        }
      }
      locked.await(10, TimeUnit.SECONDS)
    when: "the group is saved while the lock's transaction is open"
      Throwable refused = null
      def saver = Thread.start {
        try {
          fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group.id).version(group.version)
            .name("keep silent").features([value("uni")]))
        } catch (Throwable t) {
          refused = t
        }
      }
      // the lock is only committed once the save is seen waiting for it, or has ended without waiting, so the save
      // can't see the lock without having waited for it, however long it takes to get there
      def waited = reaches(saver) { it.state == Thread.State.WAITING || it.state == Thread.State.TIMED_WAITING }
      commit.countDown()
      saver.join(30000)
    then:
      waited
      refused instanceof FeatureGroupApi.LockedFeatures
      (refused as FeatureGroupApi.LockedFeatures).keys == [pastry.key]
    and: "nothing was saved"
      with(fgApi.getGroup(app1.id, group.id)) {
        name == "always wonder"
        version == group.version
        features[0].value == "tofu"
      }
    cleanup:
      commit.countDown()
      locker?.join()
  }

  def "a value missing from older data that is made locked as a group is saved can't be changed by the group"() {
    given: "a group with a feature whose value in its environment is missing, as data from before every feature had one can be"
      def env = dbEnvironment(environmentSqlApi.create(new CreateEnvironment().description("isaan")
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson).id)
      def pastry = createFeature(FeatureValueType.STRING)
      lock(dbSuperPerson, pastry, env, false)
      def value = { new FeatureGroupUpdateFeature().id(pastry.id).value(it) }
      def group = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name("always wonder").environmentId(env.id)
        .features([value("tofu")]).strategies([sally()]))
      def missing = StaticQueries.fv(env.id, pastry.id)
      db.find(DbFeatureValueVersion).where().eq("id.id", missing.id).delete()
      db.find(DbFeatureValue).where().idEq(missing.id).delete()
    and: "someone else making its value, locked, in a transaction still open"
      def made = new CountDownLatch(1)
      def commit = new CountDownLatch(1)
      def locker = Thread.start {
        db.beginTransaction().withCloseable { tx ->
          lock(dbSuperPerson, pastry, env, true)
          tx.flush()
          made.countDown()
          commit.await(30, TimeUnit.SECONDS)
          tx.commit()
        }
      }
      made.await(10, TimeUnit.SECONDS)
    when: "the group is given another value for it, and the locked value is committed once the save waits or ends"
      Throwable refused = null
      def saver = Thread.start {
        try {
          fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group.id).version(group.version)
            .name("keep silent").features([value("uni")]))
        } catch (Throwable t) {
          refused = t
        }
      }
      // committed once the save has ended, or is making the value (past seeing there is none), which can't finish until
      // the other is committed or rolled back
      def making = { Thread t ->
        def frames = t.stackTrace*.methodName
        frames.contains("createMissingFeatureValues") && frames.contains("saveFeatureValue")
      }
      def wasMaking = reaches(saver, making)
      commit.countDown()
      saver.join(30000)
      locker.join(30000)
    then: "the save is refused as made against what someone else has since changed, and the group still serves what it did"
      wasMaking
      refused instanceof FeatureGroupApi.OptimisticLockingException
      with(fgApi.getGroup(app1.id, group.id)) {
        name == "always wonder"
        version == group.version
        features[0].value == "tofu"
      }
    and: "the value is the locked one"
      StaticQueries.fv(env.id, pastry.id).locked
    cleanup:
      commit.countDown()
      locker?.join()
  }

  def "i expect that the archive strategy got a listener attached"() {
    given: "i have a mock archive strategy"
      def myArchive = Mock(ArchiveStrategy)
    when: "when i create the group sql api"
      fgApi = new FeatureGroupSqlApi(convertUtils, cacheSource, internalFeatureApi, myArchive,
        new CacheSourceFeatureGroupSqlApi(), featureMessagingPublisher)
    then: "the it self registers with the archive strategy"
      1 * myArchive.environmentArchiveListener(_)
  }

  def "i can create a couple of groups and they have the right ordering and the listGroups comes back with them"() {
    given:
      def feature =  createFeature()
    and: "i have permissions to the environment"
    when:
      def created = fgApi.createGroup(app1.id, superPerson,
        new FeatureGroupCreate().description("x").name("name").environmentId(env1.id).features(
          [new FeatureGroupUpdateFeature().id(feature.id)]
      ))
    then:
      created.version == 1
      !created.features[0].locked
      created.features[0].key == feature.key
      !created.features[0].value
    when:
      def created2 = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name("name1").environmentId(env1.id).features(
        [new FeatureGroupUpdateFeature().id(feature.id)]).strategies([new GroupRolloutStrategy().percentage(20).name("fred")]))
    and:
      def all = fgApi.listGroups(app1.id, 20, null, 0, SortOrder.ASC, null, permsToEnv1)
    then:
      all.count == 2
      all.featureGroups.size() == 2
      all.featureGroups[1].order > all.featureGroups[0].order
      all.featureGroups[0].id == created.id
      !all.featureGroups[0].hasStrategy
      all.featureGroups[1].id == created2.id
      all.featureGroups[1].name == created2.name
      all.featureGroups[1].hasStrategy
      !fgApi.getGroup(app1.id, created2.id).features[0].value
      fgApi.getGroup(app1.id, created2.id).strategies[0].name == "fred"
      1 * cacheSource.publishFeatureChange(StaticQueries.fv(env1.id, feature.id))
  }

  def "i can create a feature group and then update it"() {
    given: "i delete all existing features"
      applicationSqlApi.getApplicationFeatures(app1.id, Opts.empty()).each {
        applicationSqlApi.deleteApplicationFeature(app1.id, it.key)
      }
    and:
      def feature = createFeature()
      def feature2 = createFeature(FeatureValueType.NUMBER)
    when:
      def created = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name("name").environmentId(env1.id).features(
        [new FeatureGroupUpdateFeature().id(feature.id)]
      ))
    and:
      def getit = fgApi.getGroup(app1.id, created.id)
    and:
      def featureValues = fgApi.getFeaturesForEnvironment(app1.id, env1.id)
    then:
      getit.id == created.id
      getit.name == "name"
      getit.features.size() == 1
      getit.features[0].id == feature.id
      !getit.features[0].value
      getit.features[0].key == feature.key
      getit.features[0].name == feature.name
      featureValues.size() == 2
      with(featureValues.find({it.key == feature.key})) {
//        it.value == false
        it.locked == false
        it.id == feature.id
      }
      with(featureValues.find({it.key == feature2.key})) {
//        it.value == null
        it.locked == false
        it.id == feature2.id
      }
    when:
      fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate()
        .id(created.id)
        .version(created.version)
        .name("fred")
        .features([
        new FeatureGroupUpdateFeature().id(feature.id),
        new FeatureGroupUpdateFeature().id(feature2.id).value(123.67)]))
    and:
      getit = fgApi.getGroup(app1.id, created.id)
      def f1 = getit.features.find({it.id == feature.id})
      def f2 = getit.features.find({it.id == feature2.id})
    then:
      getit.name == "fred"
      getit.features.size() == 2
      !f1.value
      f1.key == feature.key
      f2.value == 123.67
      f2.key == feature2.key
      f2.name == feature2.name
    when: "i delete the first feature"
      applicationSqlApi.deleteApplicationFeature(app1.id, feature.key)
    and: "i get the updated feature group"
      getit = fgApi.getGroup(app1.id, created.id)
    then:
      getit.features.size() == 1
      getit.features.find({ it.key == feature.key }) == null
      getit.features.find({ it.key == feature2.key }) != null
    when: "i undelete the first feature"
      def deletedFeature = applicationSqlApi.getApplicationFeatureByKey(app1.id, feature.key, Opts.opts(FillOpts.Archived))
      applicationSqlApi.updateApplicationFeature(app1.id, deletedFeature, true, superPerson, Opts.empty())
    and: "i get the feature group again"
      getit = fgApi.getGroup(app1.id, created.id)
    then:
      getit.features.size() == 2
      getit.features.find({ it.key == feature.key }) != null
      getit.features.find({ it.key == feature2.key }) != null
    when: "i update the feature group excluding the first feature (to remove it permanently)"
      def updated = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate()
        .id(created.id)
        .version(getit.version)
        .name("fred")
        .features([
          new FeatureGroupUpdateFeature().id(feature2.id).value(121.67)]))
    and:
      getit = fgApi.getGroup(app1.id, created.id)
    then: "only the second feature remains"
      getit.features.size() == 1
      getit.features[0].value == 121.67
      getit.features[0].key == feature2.key
    when: "i update the description"
      def updated2 = fgApi.updateGroup(app1.id, superPerson,
        new FeatureGroupUpdate().version(updated.version).id(created.id).description("hello").strategies([
          new GroupRolloutStrategy().percentage(20).name("fred")
        ]))
    then:
      updated2.version != updated.version
      updated2.description == 'hello'
      fgApi.getGroup(app1.id, created.id).description == 'hello'
      fgApi.listGroups(app1.id, 20, null, 0, SortOrder.ASC, env1.id, permsToEnv1).featureGroups.find({it.name == "fred"})
      fgApi.listGroups(app1.id, 20, null, 0, SortOrder.ASC, UUID.randomUUID(), permsToEnv1).count == 0
      1 * cacheSource.publishFeatureChange(StaticQueries.fv(env1.id, feature2.id))
      updated2.strategies[0].id.startsWith("!")
      updated2.strategies[0].id.length() == 4
  }

  def "modifications to a feature group cause expected published features"() {
    given: "i create 2 features"
      List<Feature> features = []
      (1..2).each {
        features.add(createFeature(FeatureValueType.NUMBER))
      }
    and: "i have a feature group with a strategy"
      def created = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id).strategies([new GroupRolloutStrategy().percentage(20).name("fred")])
      )
    and: "i have the cache source reader for feature groups"
      def fgSource = new CacheSourceFeatureGroupSqlApi()
    when: "i update the group adding one "
      def updated = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate()
        .id(created.id)
        .version(created.version)
        .features([
          new FeatureGroupUpdateFeature().id(features[0].id).value(121.67)]))
      def strategies1 = fgSource.collectStrategiesFromGroupsForEnvironmentFeature(env1.id, features[0].id)
    then:
      1 * cacheSource.publishFeatureChange( { DbFeatureValue f ->
        f.environment.id == env1.id && f.feature.id == features[0].id
      })
      strategies1.size() == 1
      strategies1[0].value == 121.67
      strategies1[0].name == 'fred'
      strategies1[0].percentage == 20
      strategies1[0].attributes == null
    when: "i ask for the collection of feature ids + environments"
      def collected = fgSource.collectStrategiesFromEnvironmentsWithFeatures([env1.id], [features[0].id, features[1].id])
    then:
      collected.size() == 1
      collected[0].name == 'fred'
      collected[0].value == 121.67
      collected[0].envId == env1.id
      collected[0].featureId == features[0].id
      collected[0].featureGroupId == updated.id
    when: "i remove the first feature and add a second feature"
      def updatedAddedRemoved = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate()
        .id(created.id)
        .version(updated.version)
        .features([
          new FeatureGroupUpdateFeature().id(features[1].id).value(12.2)]))
      def strategiesEnv = fgSource.collectStrategiesFromGroupsForEnvironment(env1.id)
    then:
      1 * cacheSource.publishFeatureChange({ DbFeatureValue f ->
        f.feature.id == features[1].id || f.feature.id == features[0].id
      })
      1 * cacheSource.publishFeatureChange({ DbFeatureValue f ->
        f.feature.id == features[1].id || f.feature.id == features[0].id
      })
      strategiesEnv[features[1].id]
      strategiesEnv[features[1].id].size() == 1
      strategiesEnv[features[1].id][0].value == 12.2
      strategiesEnv[features[1].id][0].percentage == 20
    when: "i update an existing value, the feature is published"
      def updatedFeature = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate()
        .id(created.id)
        .version(updatedAddedRemoved.version)
        .features([
          new FeatureGroupUpdateFeature().id(features[1].id).value(167.88)]))
    then:
      1 * cacheSource.publishFeatureChange({ DbFeatureValue f ->
        f.feature.id == features[1].id
      })
    when: "i update the strategy, the feature publishes"
      def updatedStrategy = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate()
        .id(created.id)
        .version(updatedFeature.version)
        .strategies([new GroupRolloutStrategy().percentage(25).name("fred")]))
      strategiesEnv = fgSource.collectStrategiesFromGroupsForEnvironment(env1.id)
    then:
      1 * cacheSource.publishFeatureChange({ DbFeatureValue f ->
        f.feature.id == features[1].id
      })
      strategiesEnv[features[1].id][0].percentage == 25
  }

  def "two groups, same features in each but with different values and strategies, creating"() {
    given: "i create 2 features"
      def key = RandomStringUtils.randomAlphabetic(10)
      def feature1 =
        applicationSqlApi.createApplicationFeature(app1.id,
          new CreateFeature().description(key).name(key).key(key).valueType(FeatureValueType.NUMBER),
          superPerson, Opts.empty()).find { it.key == key }
      key = RandomStringUtils.randomAlphabetic(10)
      def feature2 =
        applicationSqlApi.createApplicationFeature(app1.id,
          new CreateFeature().description("x").name(key).key(key).valueType(FeatureValueType.BOOLEAN),
          superPerson, Opts.empty()).find { it.key == key }
    when: "i have a feature group with a percentage strategy"
      def group1 = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id).strategies([new GroupRolloutStrategy().percentage(20).name("fred")])
        .features([
          new FeatureGroupUpdateFeature().value(6).id(feature1.id),
          new FeatureGroupUpdateFeature().value(false).id(feature2.id)
        ])
      )
    then: "both of the features get republished"
      1 * cacheSource.publishFeatureChange({ DbFeatureValue fv -> fv.feature.id == feature1.id })
      1 * cacheSource.publishFeatureChange({ DbFeatureValue fv -> fv.feature.id == feature2.id })
    when: "i have a feature group with an attribute strategy"
      def group2 = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id)
        .strategies([sally()])
        .features([
          new FeatureGroupUpdateFeature().value(12).id(feature1.id),
          new FeatureGroupUpdateFeature().value(true).id(feature2.id)
        ])
      )
    then: "both of the features get republished"
      1 * cacheSource.publishFeatureChange({ DbFeatureValue fv -> fv.feature.id == feature1.id })
      1 * cacheSource.publishFeatureChange({ DbFeatureValue fv -> fv.feature.id == feature2.id })
    when: "i set the second group to have an order BEFORE the first group"
      group2 = fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group2.id).version(group2.version).order(group1.order-1))
    and: "i have the cache source reader for feature groups"
      def fgSource = new CacheSourceFeatureGroupSqlApi()
    and: "i ask for environment strategies"
      def envStrategies = fgSource.collectStrategiesFromGroupsForEnvironment(env1.id)
      def f1Strategies = envStrategies[feature1.id]
      def f2Strategies = envStrategies[feature2.id]
    then: "the strategies allocated to both features should have two strategies in them"
      f2Strategies
      f1Strategies
      f1Strategies.size() == 2
      f2Strategies.size() == 2
    and: "the second group should have the first strategy"
      f1Strategies[0].id == group2.strategies[0].id
      f1Strategies[1].id == group1.strategies[0].id
      f2Strategies[0].id == group2.strategies[0].id
      f2Strategies[1].id == group1.strategies[0].id
    and: "and feature1 has numeric values correct to the stategy and ordering"
      f1Strategies[0].value == 12
      f1Strategies[1].value == 6
    and: "and feature2 has numeric values correct to the stategy and ordering"
      f2Strategies[0].value == true
      f2Strategies[1].value == false
    when: "i delete the second group"
      fgApi.deleteGroup(app1.id, superPerson, group2.id)
    then: "both of the features get republished"
      1 * cacheSource.publishFeatureChange({ DbFeatureValue fv -> fv.feature.id == feature1.id })
      1 * cacheSource.publishFeatureChange({ DbFeatureValue fv -> fv.feature.id == feature2.id })
  }

  def "no publishing when no strategy"() {
    given: "i create have a feature"
      def feature = createFeature()
    when: "i create a feature group without a strategy"
      def group2 = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id)
        .features([
          new FeatureGroupUpdateFeature().value(12).id(feature.id),
        ])
      )
    then: "nothing publishes"
      0 * cacheSource.publishFeatureChange(_)
    when: "i delete that group"
      fgApi.deleteGroup(app1.id, superPerson, group2.id)
    then: "nothing publishes and the group is deleted"
      0 * cacheSource.publishFeatureChange(_)
      0 * fgApi.getGroup(app1.id, superPerson, group2.id)
  }

  def "a group's strategy reaching a feature is sent as a strategy change only, not as a change to its lock or value"() {
    given: "a boolean feature, whose value starts false"
      def feature = createFeature()
      List<FeatureMessagingParameter> sent = []
    when: "a group with a strategy is made with it"
      fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("chago").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id).strategies([new GroupRolloutStrategy().percentage(20).name("kwong")])
        .features([new FeatureGroupUpdateFeature().id(feature.id).value(true)]))
    then:
      1 * featureMessagingPublisher.publish({ FeatureMessagingParameter p ->
        p.operation == FeatureMessagingOperation.UPDATE && p.featureValue.feature.id == feature.id }, _) >> { args -> sent.add(args[0]) }
      sent[0].featureGroupStrategyUpdates.hasChanged
      !sent[0].lockUpdate.hasChanged
      !sent[0].defaultValueUpdate.hasChanged
  }

  def "a value missing from older data that a group without strategies makes is published to Edge"() {
    given: "a production environment of its own, and a boolean feature whose value there is missing, as data from before every feature had one can be"
      def env = environmentSqlApi.create(new CreateEnvironment().description("isaan").production(true)
        .name(RandomStringUtils.secure().nextAlphabetic(10)), app1.id, superPerson)
      def feature = createFeature()
      def made = StaticQueries.fv(env.id, feature.id)
      db.find(DbFeatureValueVersion).where().eq("id.id", made.id).delete()
      db.find(DbFeatureValue).where().idEq(made.id).delete()
    when: "a group without a strategy is made with it"
      fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("tofu").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env.id).features([new FeatureGroupUpdateFeature().id(feature.id)]))
    then: "the value it starts with is made, and Edge is sent it"
      1 * cacheSource.publishFeatureChange({ DbFeatureValue fv -> fv.feature.id == feature.id && fv.environment.id == env.id })
      StaticQueries.fv(env.id, feature.id).locked
  }

  @CompileStatic
  int featureGroupCount(UUID envId) {
    return new QDbFeatureGroup().select(QDbFeatureGroup.Alias.id).whenArchived.isNull().environment.id.eq(envId).findCount()
  }

  @CompileStatic
  DbEnvironment env(UUID envId) {
    return new QDbEnvironment().id.eq(envId).whenArchived.isNull().findOne()
  }

  def "when i get a request from the archiving of envrironments, it removes all feature groups"() {
    given: "i create a feature group without a strategy"
      def group = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id)
      )
    when: "i count feature groups"
      def count = featureGroupCount(env1.id)
    then: "there should be at least one"
      count > 0
    when: "i archive the environment"
      fgApi.archiveEnvironment(env(env1.id))
    then: "there are no feature groups for this environment"
      featureGroupCount(env1.id) == 0
  }

  def "when i delete a feature, it is removed from the feature groups"() {
    given: "i have a feature"
      def feature = createFeature()
    and: "i create a couple of groups with that feature"
      def group1 = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id)
        .features([new FeatureGroupUpdateFeature().value(true).id(feature.id),])
      )
      def group2 = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("x").name(RandomStringUtils.randomAlphabetic(10))
        .environmentId(env1.id)
        .features([new FeatureGroupUpdateFeature().value(true).id(feature.id),])
      )
    when: "i get the two groups"
      def getGroup1 = fgApi.getGroup(app1.id, group1.id)
      def getGroup2 = fgApi.getGroup(app1.id, group2.id)
    then:
      getGroup1.features[0].id == feature.id
      getGroup2.features[0].id == feature.id
    when: "i delete the feature"
      applicationSqlApi.deleteApplicationFeature(app1.id, feature.key)
    and: "refresh the two groups"
      getGroup1 = fgApi.getGroup(app1.id, group1.id)
      getGroup2 = fgApi.getGroup(app1.id, group2.id)
    then:
      getGroup1.features.size() == 0
      getGroup2.features.size() == 0
  }

  def "a value a feature group makes where its environment's policy says new values start retired is sent as created retired"() {
    given: "an environment whose policy says new values start retired, and a string feature whose value there is missing"
      def policy = new EnvironmentPolicySqlApi(convertUtils).create(portfolio.id, new CreateEnvironmentPolicy()
        .name("retired " + RandomStringUtils.secure().nextAlphabetic(6)).retireDefault(true), superPerson)
      def env = environmentSqlApi.create(new CreateEnvironment().description("isaan")
        .name(RandomStringUtils.secure().nextAlphabetic(10)).policyId(policy.id), app1.id, superPerson)
      def featureKey = RandomStringUtils.secure().nextAlphabetic(10)
      def feature = applicationSqlApi.createApplicationLevelFeature(app1.id, new CreateFeature().name(featureKey)
        .description(featureKey).key(featureKey).valueType(FeatureValueType.STRING), superPerson, Opts.empty())
      def fvId = db.find(DbFeatureValue).where().eq("environment.id", env.id).eq("feature.id", feature.id).findOne().id
      db.find(DbFeatureValueVersion).where().eq("id.id", fvId).delete()
      db.find(DbFeatureValue, fvId).delete()
      List<FeatureMessagingParameter> created = []
    when: "a group in that environment is given the feature"
      fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().name(RandomStringUtils.secure().nextAlphabetic(10))
        .environmentId(env.id).features([new FeatureGroupUpdateFeature().id(feature.id).value("tofu")]))
    then:
      (1.._) * featureMessagingPublisher.publish({ FeatureMessagingParameter p -> p.operation == FeatureMessagingOperation.CREATE }, _) >>
        { FeatureMessagingParameter p, UUID org -> created.add(p) }
      db.find(DbFeatureValue).where().eq("environment.id", env.id).eq("feature.id", feature.id).findOne().retired
      created.size() == 1
      with(created[0].retiredUpdate) { hasChanged && updated && !previous }
  }

  def "the feature values of an environment carry what each feature group with a strategy gives them, in the groups' order"() {
    given: "two features, and a feature group with a strategy that gives the first one a value"
      def chago = createFeature(FeatureValueType.NUMBER)
      def fiona = createFeature(FeatureValueType.NUMBER)
      def group = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("kwong pastry")
        .name(RandomStringUtils.secure().nextAlphabetic(10)).environmentId(env1.id)
        .strategies([new GroupRolloutStrategy().percentage(20).name("ormkorn")]))
      fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(group.id).version(group.version)
        .features([new FeatureGroupUpdateFeature().id(chago.id).value(12.5)]))
    and: "a group without a strategy, which gives the feature nothing"
      def noStrategy = fgApi.createGroup(app1.id, superPerson, new FeatureGroupCreate().description("uni")
        .name(RandomStringUtils.secure().nextAlphabetic(10)).environmentId(env1.id))
      fgApi.updateGroup(app1.id, superPerson, new FeatureGroupUpdate().id(noStrategy.id).version(noStrategy.version)
        .features([new FeatureGroupUpdateFeature().id(fiona.id).value(3)]))
    and: "the feature api reading the real feature groups"
      def features = new FeatureSqlApi(convertUtils, rsValidator, new CacheSourceFeatureGroupSqlApi(), updateFeatureApi)
    when:
      def values = features.getAllFeatureValuesForEnvironment(env1.id, false, Opts.empty()).featureValues
    then:
      with(values.find { it.key == chago.key }.featureGroupStrategies) {
        size() == 1
        it[0].featureGroupId == group.id
        it[0].name == "ormkorn"
        it[0].value == 12.5
      }
      !values.find { it.key == fiona.key }.featureGroupStrategies
  }
}
