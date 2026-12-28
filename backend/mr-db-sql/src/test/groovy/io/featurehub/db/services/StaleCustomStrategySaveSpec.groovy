package io.featurehub.db.services

import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy

/**
 * The admin UI saves the whole feature value it loaded, its own strategies included, even to lock or retire it. So what
 * someone else did to those strategies since the page was loaded isn't something the person saving it did, and someone who
 * can't set values can't change them whatever they send. (See StaleSharedStrategySaveSpec for shared strategies.)
 */
class StaleCustomStrategySaveSpec extends Base3Spec {
  static final RETIRE = [RoleType.RETIRE]
  static final LOCK = [RoleType.LOCK]
  static final UNLOCK = [RoleType.UNLOCK]
  static final SET = [RoleType.SET_VALUE]

  FeatureSqlApi features

  def setup() {
    features = new FeatureSqlApi(convertUtils, rsValidator, Mock(CacheSourceFeatureGroupApi),
      new UpdateFeatureApiImpl(convertUtils, Mock(CacheSource), featureMessagingCloudEventPublisher))
  }

  PersonFeaturePermission personWith(List<RoleType> roles) {
    return new PersonFeaturePermission(superPerson, ([RoleType.READ] + roles) as Set<RoleType>)
  }

  PersonFeaturePermission everything() { personWith(RoleType.values().toList()) }

  static RolloutStrategy strategy(String id, int percentage = 100000) {
    return new RolloutStrategy().id(id).name("kwong pastry $id".toString()).percentage(percentage).value('char-siu')
  }

  FeatureValue current(String key) { features.getFeatureValueForEnvironment(env1.id, key, Opts.empty()) }

  FeatureValue save(String key, FeatureValue fv, PersonFeaturePermission who) {
    return features.updateFeatureValueForEnvironment(env1.id, key, fv, who)
  }

  String featureWith(List<String> ids, boolean locked = false) {
    def key = ranName()
    applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).key(key).valueType(FeatureValueType.STRING).description('always wonder'), superPerson, Opts.empty())
    save(key, current(key).value('tofu').locked(locked).rolloutStrategies(ids.collect { strategy(it) }), everything())
    return key
  }

  List<String> order(String key) { current(key).rolloutStrategies*.id }

  static Class refusal(Closure action) {
    try {
      action()
      return null
    } catch (FeatureApi.NoAppropriateRole | FeatureApi.LockedException | OptimisticLockingException e) {
      return e.class
    }
  }

  def "someone with only #roles can #what from a page loaded before someone else reordered the strategies"() {
    given:
      def key = featureWith(['ling', 'orm1', 'uni1'], what == 'unlock')
      def page = current(key)
    and: "someone else reorders them"
      def fresh = current(key)
      Collections.reverse(fresh.rolloutStrategies)
      save(key, fresh.locked(false), everything())
      if (what == 'unlock') save(key, current(key).locked(true), everything())
    when:
      if (what == 'retire') page.retired(true) else page.locked(what == 'lock')
      save(key, page, personWith(roles))
    then: "it is done, and their order stands"
      with(current(key)) {
        retired == (what == 'retire')
        locked == (what == 'lock')
        value == 'tofu'
        rolloutStrategies == [strategy('uni1'), strategy('orm1'), strategy('ling')]
      }
    where:
      roles  | what
      RETIRE | 'retire'
      LOCK   | 'lock'
      UNLOCK | 'unlock'
  }

  def "someone who can set values and saves a page loaded before a reorder keeps the new order, unless they reordered too"() {
    given:
      def key = featureWith(['ling', 'orm1', 'uni1'])
      def untouched = current(key)
      def reordered = current(key)
      def added = current(key)
      def fresh = current(key)
      Collections.reverse(fresh.rolloutStrategies)
      save(key, fresh, everything())
    when: "they only change the value"
      save(key, untouched.value('juad'), personWith(SET))
    then:
      order(key) == ['uni1', 'orm1', 'ling']
      current(key).value == 'juad'
    when: "they add one before orm1"
      added.rolloutStrategies.add(1, strategy('abu1'))
      save(key, added, personWith(SET))
    then:
      order(key) == ['uni1', 'abu1', 'orm1', 'ling']
    when: "they reorder what they loaded"
      reordered.rolloutStrategies([strategy('orm1'), strategy('ling'), strategy('uni1')])
      save(key, reordered, personWith(SET))
    then:
      order(key) == ['orm1', 'ling', 'uni1', 'abu1']
  }

  static final TAMPERING = [
    'reorder': { FeatureValue fv -> fv.rolloutStrategies([strategy('uni1'), strategy('ling'), strategy('orm1')]) },
    'change' : { FeatureValue fv -> fv.rolloutStrategies[1].percentage(990000) },
    'add'    : { FeatureValue fv -> fv.rolloutStrategies.add(1, strategy('abu1')) },
    'repeat' : { FeatureValue fv -> fv.rolloutStrategies.add(strategy('ling')) },
    'remove' : { FeatureValue fv -> fv.rolloutStrategies.remove(1) },
  ]

  static final CLAIMED = ['the latest version', 'a stale version', 'a version that never was', 'version 0',
                          "another value's id and version", 'no id']

  def "someone with only #roles can't #what strategies, claiming to have loaded #claimed"() {
    given: "one that was reordered since the page was loaded"
      def key = featureWith(['orm1', 'ling', 'uni1'])
      def stale = current(key)
      def fresh = current(key)
      fresh.rolloutStrategies([strategy('ling'), strategy('orm1'), strategy('uni1')])
      save(key, fresh, everything())
      def before = current(key)
    and: "another whose strategies are as they would like these to be"
      def otherKey = featureWith(['uni1', 'ling', 'orm1'])
      def other = current(otherKey)
    when:
      def page = claimed == 'a stale version' ? stale : current(key)
      TAMPERING[what](page)
      switch (claimed) {
        case 'a version that never was': page.version(before.version + 100); break
        case 'version 0': page.version(0); break
        case 'no id': page.id(null); break
        case "another value's id and version": page.id(other.id).version(other.version); break
      }
      def refused = refusal { save(key, page.retired(true).locked(true), personWith(roles)) }
    then: "the strategies are exactly as they were"
      current(key).rolloutStrategies == before.rolloutStrategies
      current(otherKey).rolloutStrategies == other.rolloutStrategies
    and: "it is refused, unless what they sent matches the one it says it was made from, so changes nothing"
      refused != null || (claimed == "another value's id and version" && what == 'reorder')
    where:
      [roles, what, claimed] << [[RETIRE + LOCK, RETIRE + LOCK + UNLOCK], TAMPERING.keySet().toList(), CLAIMED].combinations()
  }
}
