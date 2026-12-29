package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.ebean.DB
import io.ebean.test.LoggedSql
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.FeatureGroupApi
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.messaging.FeatureValueChangeSource
import io.featurehub.db.model.DbFeatureGroup
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbFeatureValueVersion
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureGroup
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureGroupUpdate
import io.featurehub.mr.model.FeatureGroupUpdateFeature
import io.featurehub.mr.model.FeatureHistoryScheduledRollout
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import jakarta.persistence.PersistenceException
import kotlin.Unit

import java.time.Instant
import java.time.ZoneOffset

class UpdateInCallersTransactionSpec extends Base3Spec {
  CacheSource publishes
  FeatureMessagingPublisher webhooks
  UpdateFeatureApiImpl updateApi
  FeatureSqlApi featureApi
  FeatureGroupSqlApi groupApi
  PersonFeaturePermission perms
  Feature feature

  // what happened, in order
  List<String> events
  List<FeatureMessagingParameter> sent

  def setup() {
    events = []
    sent = []
    publishes = Mock()
    publishes.publishFeatureChange(_ as DbFeatureValue) >> { DbFeatureValue fv ->
      // DbCacheSource waits for the transaction it is called in, and so does this
      AfterCommit.INSTANCE.run {
        events.add("published")
        return Unit.INSTANCE
      }
    }
    webhooks = Mock()
    webhooks.publish(_, _) >> { FeatureMessagingParameter param, UUID orgId ->
      assert orgId == org.id
      events.add("webhook")
      sent.add(param)
    }
    updateApi = new UpdateFeatureApiImpl(convertUtils, publishes, webhooks)
    featureApi = new FeatureSqlApi(convertUtils, rsValidator, Mock(CacheSourceFeatureGroupApi), updateApi)
    groupApi = new FeatureGroupSqlApi(convertUtils, Mock(CacheSource),
      new InternalFeatureSqlApi(convertUtils, Mock(CacheSource), Mock(FeatureMessagingPublisher)), archiveStrategy,
      new CacheSourceFeatureGroupSqlApi(), Mock(FeatureMessagingPublisher))
    perms = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] as Set<RoleType>)
    feature = createFeature(FeatureValueType.STRING)
    unlock(feature)
  }

  Feature createFeature(FeatureValueType type) {
    def key = "kwong_" + ranName()
    return applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).description("kwong pastry").key(key).valueType(type), superPerson, Opts.empty())
      .find { it.key == key }
  }

  void unlock(Feature f) {
    def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, f.key, Opts.empty())
    if (fv.locked) {
      featureSqlApi.updateFeatureValueForEnvironment(env1.id, f.key, fv.locked(false), perms)
    }
  }

  FeatureGroup createGroup(String name, Feature f, Object value, boolean withStrategy = true) {
    def create = new FeatureGroupCreate().name(name + ranName()).environmentId(env1.id)
      .features([new FeatureGroupUpdateFeature().id(f.id).value(value)])
    if (withStrategy) create.strategies([new GroupRolloutStrategy().name("isaan").percentage(200000)])
    return groupApi.createGroup(app1.id, superPerson, create)
  }

  @CompileStatic
  static DbFeatureValue stored(UUID envId, UUID featureId) {
    return new QDbFeatureValue().environment.id.eq(envId).feature.id.eq(featureId).findOne()
  }

  @CompileStatic
  static List<DbFeatureValueVersion> history(UUID envId, UUID featureId) {
    return new QDbFeatureValueVersion().featureValue.environment.id.eq(envId).feature.id.eq(featureId)
      .orderBy().id.version.asc().findList()
  }

  @CompileStatic
  static void deleteHistory(UUID featureId) {
    new QDbFeatureValueVersion().feature.id.eq(featureId).delete()
  }

  @CompileStatic
  static String groupValue(UUID groupId, UUID featureId) {
    return new QDbFeatureGroupFeature().key.group.eq(groupId).key.feature.eq(featureId).findOne().value
  }

  @CompileStatic
  static DbFeatureGroup readGroup(UUID groupId) {
    return new QDbFeatureGroup().id.eq(groupId).findOne()
  }

  static long groupVersion(UUID groupId) { readGroup(groupId).version }

  /** sets the value (and the group values) in the open transaction */
  def change(Object value, List<FeatureGroupValueUpdate> groupValues = [], Closure and = null) {
    def existing = stored(env1.id, feature.id)
    def fv = convertUtils.toFeatureValue(existing, Opts.empty()).value(value)
    if (and != null) and(fv)
    return updateApi.updateFeatureValueInCallersTransaction(fv, perms, existing, groupValues, null, false, null)
  }

  def "nothing the update did is left, published or sent if the caller's transaction rolls back"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
      def before = stored(env1.id, feature.id).version
      def historyBefore = history(env1.id, feature.id).size()
    when:
      def tx = db.beginTransaction()
      def saved
      try {
        saved = change("char-siu", [new FeatureGroupValueUpdate(group.id, "ormkorn")])
      } finally {
        tx.rollback()
        tx.end()
      }
    then: "it had been saved"
      saved.version == before + 1
    and: "nothing is left of it"
      stored(env1.id, feature.id).version == before
      stored(env1.id, feature.id).defaultValue == null
      history(env1.id, feature.id).size() == historyBefore
      groupValue(group.id, feature.id) == "tofu"
    and:
      events.isEmpty()
  }

  def "the value, its strategies and its group values are saved as one version, with one webhook after the commit"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
      def other = createGroup("orm", feature, "uni")
      def before = stored(env1.id, feature.id).version
      def groupVersionBefore = groupVersion(group.id)
    when:
      def tx = db.beginTransaction()
      try {
        change("char-siu", [new FeatureGroupValueUpdate(group.id, "ormkorn"), new FeatureGroupValueUpdate(other.id, "fwend")]) {
          it.rolloutStrategies([new RolloutStrategy().name("lingling").percentage(300000).value("chago")])
        }
        events.add("before commit")
        tx.commit()
        events.add("after commit")
      } finally {
        tx.end()
      }
    then: "both wait for the caller's transaction"
      events == ["before commit", "published", "webhook", "after commit"]
    and:
      with(stored(env1.id, feature.id)) {
        version == before + 1
        defaultValue == "char-siu"
        rolloutStrategies*.name == ["lingling"]
      }
      groupValue(group.id, feature.id) == "ormkorn"
      groupValue(other.id, feature.id) == "fwend"
      groupVersion(group.id) == groupVersionBefore + 1
    and: "its history has the group strategies as they are now"
      with(history(env1.id, feature.id).last()) {
        id.version == before + 1
        featureGroupStrategies*.value as Set == ["ormkorn", "fwend"] as Set
      }
    and: "the one webhook says everything that changed"
      sent.size() == 1
      with(sent[0]) {
        operation == FeatureMessagingOperation.UPDATE
        versionUpdate.updated == before + 1
        versionUpdate.previous == before
        defaultValueUpdate.updated == "char-siu"
        strategyUpdates.updated*.type == ["added"]
        featureGroupStrategyUpdates.hasChanged
        featureGroupStrategyUpdates.updated*.type == ["changed", "changed"]
        featureGroupStrategyUpdates.updated*.old*.value as Set == ["tofu", "uni"] as Set
        featureGroupStrategyUpdates.updated*.new*.value as Set == ["ormkorn", "fwend"] as Set
      }
  }

  def "a change to only a group value gives the feature value one version, and one to the same value gives none"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
      def before = stored(env1.id, feature.id).version
    when:
      db.beginTransaction().withCloseable { tx ->
        change(null, [new FeatureGroupValueUpdate(group.id, value)])
        tx.commit()
      }
    then:
      stored(env1.id, feature.id).version == before + versions
      groupValue(group.id, feature.id) == value
      sent.size() == versions
      events.count("published") == versions
    where:
      value     | versions
      "ormkorn" | 1
      null      | 1
      "tofu"    | 0
  }

  def "a number that means the same isn't a change to a group value, and an unset boolean is false"() {
    given:
      feature = createFeature(type)
      unlock(feature)
      def group = createGroup("kwong", feature, was)
      def before = stored(env1.id, feature.id).version
    when:
      db.beginTransaction().withCloseable { tx ->
        change(type == FeatureValueType.BOOLEAN ? false : null, [new FeatureGroupValueUpdate(group.id, value)])
        tx.commit()
      }
    then:
      stored(env1.id, feature.id).version == before + versions
      groupValue(group.id, feature.id) == now
    where:
      type                     | was  | value                   | versions | now
      FeatureValueType.NUMBER  | 27   | new BigDecimal("27.00") | 0        | "27"
      FeatureValueType.NUMBER  | 27   | 28                      | 1        | "28"
      FeatureValueType.BOOLEAN | true | null                    | 1        | "false"
      FeatureValueType.BOOLEAN | true | true                    | 0        | "true"
  }

  def "the value of a group with no strategy is saved, but there is nothing to send about it"() {
    given:
      def group = createGroup("kwong", feature, "tofu", false)
      def before = stored(env1.id, feature.id).version
    when:
      db.beginTransaction().withCloseable { tx ->
        change(null, [new FeatureGroupValueUpdate(group.id, "ormkorn")])
        tx.commit()
      }
    then:
      groupValue(group.id, feature.id) == "ormkorn"
      stored(env1.id, feature.id).version == before + 1
      sent.isEmpty()
  }

  def "a locked value's group value is only changed by unlocking it"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
      def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, feature.key, Opts.empty())
      featureSqlApi.updateFeatureValueForEnvironment(env1.id, feature.key, fv.locked(true), perms)
      if (noHistory) deleteHistory(feature.id)
    when:
      db.beginTransaction().withCloseable { tx ->
        change(null, [new FeatureGroupValueUpdate(group.id, "ormkorn")])
        tx.commit()
      }
    then:
      thrown(FeatureApi.LockedException)
      groupValue(group.id, feature.id) == "tofu"
      sent.isEmpty()
    when:
      db.beginTransaction().withCloseable { tx ->
        change(null, [new FeatureGroupValueUpdate(group.id, "ormkorn")]) { it.locked(false) }
        tx.commit()
      }
    then:
      groupValue(group.id, feature.id) == "ormkorn"
      !stored(env1.id, feature.id).locked
      sent.size() == 1
    where:
      noHistory << [false, true]
  }

  def "a value with no history is updated in the caller's transaction too"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
      deleteHistory(feature.id)
      def before = stored(env1.id, feature.id).version
    when: "it is rolled back"
      db.beginTransaction().withCloseable { tx ->
        change("char-siu", [new FeatureGroupValueUpdate(group.id, "ormkorn")])
        tx.rollback()
      }
    then:
      stored(env1.id, feature.id).version == before
      history(env1.id, feature.id).isEmpty()
      groupValue(group.id, feature.id) == "tofu"
      sent.isEmpty()
    when:
      db.beginTransaction().withCloseable { tx ->
        change("char-siu", [new FeatureGroupValueUpdate(group.id, "ormkorn")])
        assert sent.isEmpty()
        tx.commit()
      }
    then:
      stored(env1.id, feature.id).version == before + 1
      history(env1.id, feature.id)*.id*.version == [before + 1]
      sent.size() == 1
      sent[0].featureGroupStrategyUpdates.updated*.new*.value == ["ormkorn"]
  }

  def "a group the feature isn't in, or that is archived, is refused"() {
    given:
      def group = createGroup("kwong", createFeature(FeatureValueType.STRING), "tofu")
      def archived = createGroup("orm", feature, "uni")
      groupApi.deleteGroup(app1.id, superPerson, archived.id)
    when:
      db.beginTransaction().withCloseable { tx ->
        change("char-siu", [new FeatureGroupValueUpdate(which == "archived" ? archived.id : group.id, "ormkorn")])
        tx.commit()
      }
    then:
      thrown(IllegalArgumentException)
      stored(env1.id, feature.id).defaultValue == null
      sent.isEmpty()
    where:
      which << ["archived", "not in it"]
  }

  def "it is refused with no transaction to take part in"() {
    given:
      db.currentTransaction()?.commit()
    when:
      change("char-siu")
    then:
      thrown(RuntimeException)
      stored(env1.id, feature.id).defaultValue == null
      sent.isEmpty()
  }

  def "a change someone else saved first is a conflict"() {
    given:
      def stale = featureSqlApi.getFeatureValueForEnvironment(env1.id, feature.key, Opts.empty())
      def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, feature.key, Opts.empty())
      featureSqlApi.updateFeatureValueForEnvironment(env1.id, feature.key, fv.value("uni"), perms)
    when:
      db.beginTransaction().withCloseable { tx ->
        updateApi.updateFeatureValueInCallersTransaction(stale.value("char-siu"), perms, stored(env1.id, feature.id), [], null, false, null)
        tx.commit()
      }
    then:
      thrown(OptimisticLockingException)
      stored(env1.id, feature.id).defaultValue == "uni"
      sent.isEmpty()
  }

  def "a group value someone else changed first is a conflict, not overwritten"() {
    given: "it was read while the group served tofu"
      def group = createGroup("kwong", feature, "tofu")
      def stale = convertUtils.toFeatureValue(stored(env1.id, feature.id), Opts.empty())
      changeGroupValue(group.id, "uni")
      sent.clear()
      events.clear()
    when:
      db.beginTransaction().withCloseable { tx ->
        updateApi.updateFeatureValueInCallersTransaction(stale, perms, stored(env1.id, feature.id),
          [new FeatureGroupValueUpdate(group.id, "char-siu")], null, false, null)
        tx.commit()
      }
    then:
      thrown(OptimisticLockingException)
      groupValue(group.id, feature.id) == "uni"
      events.isEmpty()
  }

  def "a group value that is already as asked isn't a conflict, and the rest is merged as always"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
      def stale = convertUtils.toFeatureValue(stored(env1.id, feature.id), Opts.empty())
      changeGroupValue(group.id, "uni")
    when:
      db.beginTransaction().withCloseable { tx ->
        updateApi.updateFeatureValueInCallersTransaction(stale.value("char-siu"), perms, stored(env1.id, feature.id),
          [new FeatureGroupValueUpdate(group.id, "uni")], null, false, null)
        tx.commit()
      }
    then:
      groupValue(group.id, feature.id) == "uni"
      stored(env1.id, feature.id).defaultValue == "char-siu"
  }

  def "a group saved from before its value was changed is a conflict, and doesn't put the old value back"() {
    given: "someone has the group open"
      def group = createGroup("kwong", feature, "tofu")
      def untouched = createGroup("orm", feature, "uni")
      def untouchedVersion = groupVersion(untouched.id)
      def open = groupApi.getGroup(app1.id, group.id)
      def update = new FeatureGroupUpdate().id(group.id).version(open.version).description("isaan")
        .features([new FeatureGroupUpdateFeature().id(feature.id).value("tofu")])
    when:
      changeGroupValue(group.id, "char-siu")
      groupApi.updateGroup(app1.id, superPerson, update)
    then:
      thrown(FeatureGroupApi.OptimisticLockingException)
      groupValue(group.id, feature.id) == "char-siu"
      groupVersion(untouched.id) == untouchedVersion
    when: "they load it again"
      groupApi.updateGroup(app1.id, superPerson, update.version(groupApi.getGroup(app1.id, group.id).version))
    then:
      groupValue(group.id, feature.id) == "tofu"
  }

  def "a group being saved as its value is changed is a conflict too: #saving"() {
    given: "it is changed once the save has checked the version it was sent"
      def group = createGroup("kwong", feature, "tofu")
      def update = new FeatureGroupUpdate().id(group.id).version(groupVersion(group.id)).description(description)
        .features([new FeatureGroupUpdateFeature().id(feature.id).value(value)])
      def changed = false
      def strategies = Mock(CacheSourceFeatureGroupApi) {
        collectStrategiesFromGroupsForEnvironmentFeatures(_, _) >> {
          if (!changed) {
            changed = true
            Thread.start { changeGroupValue(group.id, "char-siu") }.join()
          }
          return [:]
        }
      }
      def racing = new FeatureGroupSqlApi(convertUtils, Mock(CacheSource),
        new InternalFeatureSqlApi(convertUtils, Mock(CacheSource), Mock(FeatureMessagingPublisher)), archiveStrategy,
        strategies, Mock(FeatureMessagingPublisher))
    when:
      racing.updateGroup(app1.id, superPerson, update)
    then:
      thrown(FeatureGroupApi.OptimisticLockingException)
      groupValue(group.id, feature.id) == "char-siu"
    where:
      saving              | description | value
      "its description"   | "isaan"     | "tofu"
      "a feature's value" | null        | "uni"
  }

  def "a group is locked before what it serves is changed, as saving the group does, so neither waits for the other"() {
    given:
      def groups = [createGroup("kwong", feature, "tofu"), createGroup("orm", feature, "tofu")]
      List<String> sql = []
    when:
      db.beginTransaction().withCloseable { tx ->
        def existing = stored(env1.id, feature.id)
        def fv = convertUtils.toFeatureValue(existing, Opts.empty())
        LoggedSql.start()
        try {
          updateApi.updateFeatureValueInCallersTransaction(fv, perms, existing,
            groups.collect { new FeatureGroupValueUpdate(it.id, "char-siu") }, null, false, null)
          tx.flush()
        } finally {
          sql = LoggedSql.stop()
        }
        tx.commit()
      }
      def locks = sql.findIndexValues { it.contains("from fh_featgroup ") && it.contains("for update") }
      def changes = sql.findIndexValues { it.contains("update fh_fg_feat ") }
    then:
      locks.size() == 2
      changes.size() > 0
      locks.max() < changes.min()
      groups.every { groupValue(it.id, feature.id) == "char-siu" }
  }

  def "a group that is saved after the caller read it is a conflict, and nothing is changed"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
    when:
      db.beginTransaction().withCloseable { tx ->
        def existing = stored(env1.id, feature.id)
        readGroup(group.id)
        Thread.start {
          groupApi.updateGroup(app1.id, superPerson,
            new FeatureGroupUpdate().id(group.id).version(groupVersion(group.id)).description("isaan"))
        }.join()
        updateApi.updateFeatureValueInCallersTransaction(convertUtils.toFeatureValue(existing, Opts.empty()), perms, existing,
          [new FeatureGroupValueUpdate(group.id, "char-siu")], null, false, null)
        tx.commit()
      }
    then:
      thrown(OptimisticLockingException)
      groupValue(group.id, feature.id) == "tofu"
      readGroup(group.id).description == "isaan"
  }

  def "a group saved in a transaction that had already read it is still a conflict if it has changed since"() {
    given:
      def group = createGroup("kwong", feature, "tofu")
      def update = new FeatureGroupUpdate().id(group.id).version(groupVersion(group.id)).description("isaan")
    when:
      db.beginTransaction().withCloseable { tx ->
        readGroup(group.id)
        Thread.start { changeGroupValue(group.id, "char-siu") }.join()
        groupApi.updateGroup(app1.id, superPerson, update)
        tx.commit()
      }
    then:
      thrown(FeatureGroupApi.OptimisticLockingException)
      groupValue(group.id, feature.id) == "char-siu"
  }

  def "the webhook has the version that was saved, even if the caller's transaction is batching"() {
    given:
      def before = stored(env1.id, feature.id).version
    when:
      db.beginTransaction().withCloseable { tx ->
        tx.batchMode = true
        change("char-siu")
        tx.commit()
      }
    then:
      stored(env1.id, feature.id).version == before + 1
      sent*.versionUpdate*.updated == [before + 1]
      sent*.versionUpdate*.previous == [before]
      history(env1.id, feature.id).last().id.version == before + 1
  }

  void changeGroupValue(UUID groupId, String value) {
    db.beginTransaction().withCloseable { tx ->
      change(null, [new FeatureGroupValueUpdate(groupId, value)])
      tx.commit()
    }
  }

  def "two people's updates in one transaction each say who made them"() {
    given:
      def orm = new DbPerson.Builder().email("ormkorn-" + ranName() + "@mailinator.com").name("Kornaphat").build()
      db.save(orm)
      def ormPerms = new PersonFeaturePermission(convertUtils.toPerson(orm), perms.roles)
    when:
      db.beginTransaction().withCloseable { tx ->
        def existing = stored(env1.id, feature.id)
        updateApi.updateFeatureValueInCallersTransaction(
          convertUtils.toFeatureValue(existing, Opts.empty()).value("tofu"), perms, existing, [], null, false, null)
        updateApi.updateFeatureValueInCallersTransaction(
          convertUtils.toFeatureValue(existing, Opts.empty()).value("uni"), ormPerms, existing, [], null, false, null)
        tx.commit()
      }
    then:
      sent*.whoUpdated*.id == [superPerson.id.id, orm.id]
      sent*.defaultValueUpdate*.updated == ["tofu", "uni"]
      sent*.whenUpdated.every { it != null }
  }

  def "every other update still commits, publishes and sends its webhook on its own, whatever its caller's transaction does"() {
    given:
      def before = stored(env1.id, feature.id).version
    when:
      def tx = db.beginTransaction()
      try {
        def fv = featureApi.getFeatureValueForEnvironment(env1.id, feature.key, Opts.empty())
        featureApi.updateFeatureValueForEnvironment(env1.id, feature.key, fv.value("char-siu"), perms)
        events.add("before rollback")
        tx.rollback()
      } finally {
        tx.end()
      }
    then:
      events == ["published", "webhook", "before rollback"]
      with(stored(env1.id, feature.id)) {
        version == before + 1
        defaultValue == "char-siu"
      }
      history(env1.id, feature.id).last().id.version == before + 1
      !sent[0].featureGroupStrategyUpdates.hasChanged
  }

  def "what made the change is kept in the history, and sent with the webhook"() {
    given: "a scheduled rollout, which may since have been renamed"
      def id = UUID.randomUUID()
      def at = Instant.parse("2026-12-31T10:00:00Z")
      def source = new FeatureValueChangeSource(id, "isaan ramp", stepBack, stepBack ? null : at, stepBack ? 0 : 2, 6)
      def fv = convertUtils.toFeatureValue(stored(env1.id, feature.id), Opts.empty()).value("tofu")
    when:
      DB.execute {
        updateApi.updateFeatureValueInCallersTransaction(fv, perms, stored(env1.id, feature.id), [], source, false, null)
      }
      def latest = new FeatureHistorySqlApi().listHistory(app1.id, [env1.id], [], [], [feature.id], 2, null, true).items[0].history
    then:
      sent*.source == [source]
      latest[0].value == "tofu"
      latest[0].scheduledRollout == new FeatureHistoryScheduledRollout().id(id).stepBack(stepBack)
        .pointAt(stepBack ? null : at.atOffset(ZoneOffset.UTC))
      latest[1].scheduledRollout == null
    where:
      stepBack << [false, true]
  }

  def "a locked value changed through its lock stays locked, which needs both roles: #roles, no history: #noHistory"() {
    given:
      def group = createGroup("kwong", feature, "chago")
      def locking = convertUtils.toFeatureValue(stored(env1.id, feature.id), Opts.empty()).value("tofu").locked(true)
      featureSqlApi.updateFeatureValueForEnvironment(env1.id, feature.key, locking, perms)
      if (noHistory) deleteHistory(feature.id)
      def fv = convertUtils.toFeatureValue(stored(env1.id, feature.id), Opts.empty()).value("uni")
        .rolloutStrategies([new RolloutStrategy().name("lingling").percentage(300000).value("fiona")])
      def by = new PersonFeaturePermission(superPerson, roles as Set<RoleType>)
      def refused = false
    when:
      try {
        DB.execute {
          updateApi.updateFeatureValueInCallersTransaction(fv, by, stored(env1.id, feature.id),
            [new FeatureGroupValueUpdate(group.id, "char-siu")], null, true, null)
        }
      } catch (PersistenceException e) {
        refused = e.cause instanceof FeatureApi.NoAppropriateRole
      }
    then:
      refused == !changed
      stored(env1.id, feature.id).locked
      stored(env1.id, feature.id).defaultValue == (changed ? "uni" : "tofu")
      stored(env1.id, feature.id).rolloutStrategies*.name == (changed ? ["lingling"] : [])
      groupValue(group.id, feature.id) == (changed ? "char-siu" : "chago")
      sent.size() == (changed ? 1 : 0)
    where:
      roles                                                   | noHistory || changed
      [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] | false     || true
      [RoleType.CHANGE_VALUE, RoleType.UNLOCK]                | false     || false
      [RoleType.CHANGE_VALUE, RoleType.LOCK]                  | false     || false
      [RoleType.CHANGE_VALUE, RoleType.UNLOCK, RoleType.LOCK] | true      || true
      [RoleType.CHANGE_VALUE, RoleType.UNLOCK]                | true      || false
      [RoleType.CHANGE_VALUE, RoleType.LOCK]                  | true      || false
  }

  def "a value that isn't locked needs no lock roles, even where it could be changed through its lock"() {
    given:
      def fv = convertUtils.toFeatureValue(stored(env1.id, feature.id), Opts.empty()).value("uni")
      def by = new PersonFeaturePermission(superPerson, [RoleType.CHANGE_VALUE] as Set<RoleType>)
    when:
      DB.execute {
        updateApi.updateFeatureValueInCallersTransaction(fv, by, stored(env1.id, feature.id), [], null, true, null)
      }
    then:
      with(stored(env1.id, feature.id)) {
        !locked
        defaultValue == "uni"
      }
  }
}
