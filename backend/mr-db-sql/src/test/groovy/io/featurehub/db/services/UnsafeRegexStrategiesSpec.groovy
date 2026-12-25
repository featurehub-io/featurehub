package io.featurehub.db.services

import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbAfterMigrationJob
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationRolloutStrategy
import io.featurehub.db.model.DbFeatureGroup
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbNotification
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolioRolloutStrategy
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.db.publish.DefaultCommonCacheGenerator
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.db.utils.ComplexUpdateMigrations
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplicationRolloutStrategy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.NotificationAudience
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyViolationType
import io.featurehub.mr.model.UpdateApplicationRolloutStrategy
import io.featurehub.mr.model.UpdatePortfolioRolloutStrategy
import io.ebean.Database
import kotlin.jvm.functions.Function0
import org.glassfish.hk2.api.ServiceLocator

/**
 * The after-migration job that disables saved strategies with a rule whose regular expression is too slow to check,
 * publishes them, and tells the people concerned; and that such a strategy stays off until its rule is fixed.
 */
class UnsafeRegexStrategiesSpec extends Base3Spec {
  static final String SLOW = '^(a+)+$'
  static final String SAFE = '^khon kaen$'
  /** refused when saved, as it isn't JavaScript, but it never matches, so it costs nothing to run */
  static final String NOT_JS = '(?i)^ling$'

  CacheSource publisher
  FeatureMessagingPublisher messages
  InternalFeatureSqlApi features
  FeatureGroupSqlApi groups
  NotificationSqlApi notifications
  ApplicationRolloutStrategySqlApi appStrategies
  PortfolioRolloutStrategySqlApi portfolioStrategies
  UnsafeRegexStrategies job
  DbPerson ormDb
  Person orm

  def setup() {
    publisher = Mock(CacheSource)
    messages = Mock(FeatureMessagingPublisher)
    features = new InternalFeatureSqlApi(convertUtils, publisher, messages)
    groups = new FeatureGroupSqlApi(convertUtils, publisher, features, archiveStrategy, new CacheSourceFeatureGroupSqlApi(), messages)
    notifications = new NotificationSqlApi(convertUtils)
    appStrategies = new ApplicationRolloutStrategySqlApi(convertUtils, features)
    portfolioStrategies = new PortfolioRolloutStrategySqlApi(convertUtils, features)
    // the change is recorded as made by a superuser of the organisation
    def people = Mock(InternalPersonApi) { findSuperUserToBlame(_) >> dbSuperPerson }
    job = new UnsafeRegexStrategies(convertUtils, features, people,
      groups, notifications, publisher, messages)

    ormDb = new DbPerson.Builder().name("Orm Kornaphat").email("${ranName()}-orm@sethratanapong.example".toString())
      .personType(PersonType.PERSON).build()
    db.save(ormDb)
    orm = convertUtils.toPerson(ormDb)
    // she works in the portfolio, so can still see what a notice about its strategies names
    def bakers = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("bakers ${ranName()}"), superPerson)
    groupSqlApi.systemAddPersonsToGroup(bakers.id, [ormDb.id], Opts.empty())
    commit()
  }

  // the job's work is done in transactions of its own, which only see what the test has committed
  void commit() {
    db.currentTransaction()?.commitAndContinue()
  }

  static RolloutStrategyAttribute regexRule(String pattern) {
    new RolloutStrategyAttribute().id('uni').type(RolloutStrategyFieldType.STRING).fieldName('city')
      .conditional(RolloutStrategyAttributeConditional.REGEX).values([pattern])
  }

  PersonFeaturePermission as(Person person) {
    new PersonFeaturePermission.Builder().person(person).roles(RoleType.values().toList().toSet())
      .appRoles(ApplicationRoleType.values().toList().toSet()).build()
  }

  /** a string feature whose value in env1 Orm saved with these strategies, before the check refused slow patterns */
  String featureWith(RolloutStrategy... strategies) {
    def key = "juad_${ranName()}".toString()
    applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).key(key).valueType(FeatureValueType.STRING).description('tofu'), superPerson, Opts.empty())
    def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
    featureSqlApi.updateFeatureValueForEnvironment(env1.id, key, fv.locked(false).valueString('fwend')
      .rolloutStrategies(strategies.toList()), as(orm))
    commit()
    return key
  }

  DbFeatureValue value(String key) {
    def fv = db.find(DbFeatureValue).where().eq('environment.id', env1.id).eq('feature.key', key).findOne()
    fv.refresh()
    return fv
  }

  UUID appStrategyWith(String pattern, boolean disabled = false) {
    def made = appStrategies.createStrategy(app1.id, new CreateApplicationRolloutStrategy().name("chago ${ranName()}")
      .disabled(false).attributes([regexRule(SAFE)]), ormDb.id, Opts.empty())
    def saved = db.find(DbApplicationRolloutStrategy, made.id)
    saved.strategy.attributes = [regexRule(pattern)]
    saved.strategy.disabled = disabled
    saved.markAsDirty()
    saved.save()
    commit()
    return made.id
  }

  UUID portfolioStrategyWith(String pattern) {
    def made = portfolioStrategies.createStrategy(portfolio.id, new CreatePortfolioRolloutStrategy().name("fiona ${ranName()}")
      .disabled(false).attributes([regexRule(SAFE)]), ormDb.id, Opts.empty())
    def saved = db.find(DbPortfolioRolloutStrategy, made.id)
    saved.strategy.attributes = [regexRule(pattern)]
    saved.markAsDirty()
    saved.save()
    commit()
    return made.id
  }

  /** a group Orm made, of a new feature, whose strategy has this pattern */
  List groupWith(String pattern) {
    def key = "char_siu_${ranName()}".toString()
    applicationSqlApi.createApplicationFeature(app1.id,
      new CreateFeature().name(key).key(key).valueType(FeatureValueType.BOOLEAN).description('uni'), superPerson, Opts.empty())
    def feature = applicationSqlApi.getApplicationFeatureByKey(app1.id, key, Opts.empty())
    def made = groups.createGroup(app1.id, orm, new FeatureGroupCreate().name("abu chicken ${ranName()}")
      .environmentId(env1.id).features([new io.featurehub.mr.model.FeatureGroupUpdateFeature().id(feature.id).value(true)])
      .strategies([new GroupRolloutStrategy().name('kwong').attributes([regexRule(SAFE)])]))
    def group = db.find(DbFeatureGroup, made.id)
    def strategies = group.strategies
    strategies[0].attributes = [regexRule(pattern)]
    group.strategies = strategies
    group.markAsDirty()
    group.save()
    commit()
    return [made.id, feature.id]
  }

  def <T> T fresh(Class<T> type, UUID id) {
    def found = db.find(type, id)
    db.refresh(found)
    return found
  }

  /** who was told about it: the person, the portfolio whose admins were, and the superusers (no one in particular) */
  List told(UUID subjectId) {
    def notices = noticesAbout(subjectId)
    [NotificationAudience.PERSON, NotificationAudience.PORTFOLIO_ADMIN, NotificationAudience.SUPERADMIN].collect { a ->
      def n = notices.find { it.audience == a.name() }
      a == NotificationAudience.PERSON ? n?.person?.id : (a == NotificationAudience.PORTFOLIO_ADMIN ? n?.portfolio?.id : (n == null ? 'none' : null))
    }
  }

  List<DbNotification> noticesAbout(UUID subjectId) {
    db.find(DbNotification).where().eq('subjectId', subjectId).findList()
  }

  def "a saved feature value strategy with a slow pattern is disabled, published and told about, and its other strategies are left as they are"() {
    given:
      def key = featureWith(new RolloutStrategy().id('ling').name('lingling').value('kwong').attributes([regexRule(SLOW)]),
        new RolloutStrategy().id('orm').name('ormkorn').value('pastry').attributes([regexRule(SAFE)]))
      def fvId = value(key).id
      def version = value(key).version
    when:
      job.disableAll()
    then:
      def fv = value(key)
      fv.rolloutStrategies.find { it.id == 'ling' }.disabled
      !fv.rolloutStrategies.find { it.id == 'orm' }.disabled
      fv.version > version
      fv.whoUpdated.id == dbSuperPerson.id
      (1.._) * publisher.publishFeatureChange({ it.id == fvId })
    and: "Edge is sent only the strategy that is still on"
      new DefaultCommonCacheGenerator().collectCombinedRolloutStrategies(fv, null)*.id == ['orm']
    and: "Orm, who last changed it, the portfolio's admins and the superusers are told"
      def notices = noticesAbout(fvId)
      notices*.audience.toSet() == [NotificationAudience.PERSON.name(), NotificationAudience.PORTFOLIO_ADMIN.name(),
                                    NotificationAudience.SUPERADMIN.name()].toSet()
      notices.find { it.audience == NotificationAudience.PERSON.name() }.person.id == ormDb.id
      notices.find { it.audience == NotificationAudience.PORTFOLIO_ADMIN.name() }.portfolio.id == portfolio.id
      notices.every {
        it.code == NotificationSqlApi.STRATEGY_UNSAFE_REGEX_DISABLED && it.severity == 'WARNING' &&
          it.params.kind == 'FEATURE_VALUE' && it.params.strategyName == 'lingling' && it.params.pattern == SLOW &&
          it.params.featureKey == key && it.params.environmentId == env1.id.toString() && it.params.attribute == 'city'
      }
    and: "Orm sees it"
      notifications.list(ormDb.id).any { it.subjectId == fvId }
  }

  def "a saved application strategy, portfolio strategy and feature group strategy with a slow pattern are disabled and told about"() {
    given:
      def appId = appStrategyWith(SLOW)
      def portId = portfolioStrategyWith(SLOW)
      def (groupId, featureId) = groupWith(SLOW)
    when:
      job.disableAll()
    then:
      fresh(DbApplicationRolloutStrategy, appId).strategy.disabled
      fresh(DbPortfolioRolloutStrategy, portId).strategy.disabled
      fresh(DbFeatureGroup, groupId).strategies[0].disabled
    and: "the group's features are published again, and Edge is no longer sent its strategy"
      (1.._) * publisher.publishFeatureChange({ it.feature.id == featureId })
      new CacheSourceFeatureGroupSqlApi().collectStrategiesFromGroupsForEnvironmentFeatures(env1.id, [featureId]).isEmpty()
    and: "Orm, who last changed the shared strategies, the portfolio's admins and the superusers are told"
      // a group doesn't record who made it, so only its portfolio's admins and the superusers are told about it
      told(appId) == [ormDb.id, portfolio.id, null]
      told(portId) == [ormDb.id, portfolio.id, null]
      told(groupId) == [null, portfolio.id, null]
      noticesAbout(appId)[0].params.kind == 'APPLICATION_STRATEGY'
      noticesAbout(portId)[0].params.kind == 'PORTFOLIO_STRATEGY'
      noticesAbout(groupId)[0].params.kind == 'FEATURE_GROUP'
  }

  def "running it again disables nothing more and tells no one again"() {
    given:
      def key = featureWith(new RolloutStrategy().id('ling').name('lingling').value('kwong').attributes([regexRule(SLOW)]))
      def appId = appStrategyWith(SLOW)
      job.disableAll()
      def fvVersion = value(key).version
      def told = noticesAbout(value(key).id).size() + noticesAbout(appId).size()
    when:
      def again = job.disableAll()
    then:
      again == 0
      value(key).version == fvVersion
      noticesAbout(value(key).id).size() + noticesAbout(appId).size() == told
  }

  def "a strategy with only safe patterns, or already disabled, is left alone and nobody is told"() {
    given:
      def key = featureWith(new RolloutStrategy().id('ling').name('lingling').value('kwong').attributes([regexRule(SAFE)]),
        new RolloutStrategy().id('orm').name('ormkorn').value('pastry').disabled(true).attributes([regexRule(SLOW)]))
      def version = value(key).version
      def appId = appStrategyWith(SLOW, true)
    when:
      job.disableAll()
    then:
      value(key).version == version
      !value(key).rolloutStrategies.find { it.id == 'ling' }.disabled
      noticesAbout(value(key).id).isEmpty()
      noticesAbout(appId).isEmpty()
  }

  def "a strategy disabled for a slow pattern stays off until the pattern is fixed: a feature value"() {
    given:
      def key = featureWith(new RolloutStrategy().id('ling').name('lingling').value('kwong').attributes([regexRule(SLOW)]))
      job.disableAll()
      def checking = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(io.featurehub.db.publish.CacheSourceFeatureGroupApi), updateFeatureApi)
      def fv = checking.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
    when: "its lock is changed, and the strategy kept disabled"
      checking.updateFeatureValueForEnvironment(env1.id, key, fv.locked(true), as(superPerson))
    then:
      notThrown(Exception)
      value(key).locked
      value(key).rolloutStrategies[0].disabled
    when: "the strategy is turned on again with the same pattern"
      def again = checking.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
      again.locked(false).rolloutStrategies[0].disabled(false)
      checking.updateFeatureValueForEnvironment(env1.id, key, again, as(superPerson))
    then:
      def e = thrown(RolloutStrategyValidator.InvalidStrategyCombination)
      e.failure.customStrategyViolations.values().flatten()*.violation.contains(RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX)
    when: "it is turned on with the pattern fixed"
      def fixed = checking.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
      fixed.locked(false).rolloutStrategies[0].disabled(false).attributes([regexRule(SAFE)])
      checking.updateFeatureValueForEnvironment(env1.id, key, fixed, as(superPerson))
    then:
      !value(key).rolloutStrategies[0].disabled
  }

  def "a strategy disabled for a slow pattern stays off until the pattern is fixed: an application and a portfolio strategy"() {
    given:
      def appId = appStrategyWith(SLOW)
      def portId = portfolioStrategyWith(SLOW)
      job.disableAll()
    when: "they are renamed, and kept disabled"
      appStrategies.updateStrategy(app1.id, appId, new UpdateApplicationRolloutStrategy().name("isaan ${ranName()}"), superuser, Opts.empty())
      portfolioStrategies.updateStrategy(portfolio.id, portId, new UpdatePortfolioRolloutStrategy().name("isaan ${ranName()}"), superuser, Opts.empty())
    then:
      notThrown(Exception)
    when: "the application strategy is turned on again"
      appStrategies.updateStrategy(app1.id, appId, new UpdateApplicationRolloutStrategy().disabled(false), superuser, Opts.empty())
    then:
      thrown(RolloutStrategyValidator.UnsafeRegexException)
      fresh(DbApplicationRolloutStrategy, appId).strategy.disabled
    when: "the portfolio strategy is turned on again"
      portfolioStrategies.updateStrategy(portfolio.id, portId, new UpdatePortfolioRolloutStrategy().disabled(false), superuser, Opts.empty())
    then:
      thrown(RolloutStrategyValidator.UnsafeRegexException)
    when: "they are turned on with the pattern fixed"
      appStrategies.updateStrategy(app1.id, appId, new UpdateApplicationRolloutStrategy().disabled(false)
        .attributes([regexRule(SAFE)]), superuser, Opts.empty())
      portfolioStrategies.updateStrategy(portfolio.id, portId, new UpdatePortfolioRolloutStrategy().disabled(false)
        .attributes([regexRule(SAFE)]), superuser, Opts.empty())
    then:
      !fresh(DbApplicationRolloutStrategy, appId).strategy.disabled
      !fresh(DbPortfolioRolloutStrategy, portId).strategy.disabled
  }

  def "disabling or enabling an application strategy publishes the feature values it is attached to again"() {
    given: "a feature value with the strategy attached"
      def appId = appStrategyWith(SAFE)
      def key = featureWith()
      def fv = featureSqlApi.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
      featureSqlApi.updateFeatureValueForEnvironment(env1.id, key, fv.rolloutStrategyInstances([
        new io.featurehub.mr.model.RolloutStrategyInstance().strategyId(appId).value('kwong')]), as(superPerson))
      commit()
      def fvId = value(key).id
    when:
      appStrategies.updateStrategy(app1.id, appId, new UpdateApplicationRolloutStrategy().disabled(true), superuser, Opts.empty())
    then:
      (1.._) * publisher.publishFeatureChange({ it.id == fvId })
  }

  def "a pattern that only isn't JavaScript is left on, as it never matches, and its strategy can still be updated"() {
    given: "a rule whose other pattern matches, and a shared strategy"
      def key = featureWith(new RolloutStrategy().id('ling').name('lingling').value('kwong')
        .attributes([regexRule(NOT_JS).values([NOT_JS, '^orm$'])]))
      def appId = appStrategyWith(NOT_JS)
      def version = value(key).version
    when:
      job.disableAll()
    then:
      value(key).version == version
      !value(key).rolloutStrategies[0].disabled
      !fresh(DbApplicationRolloutStrategy, appId).strategy.disabled
      noticesAbout(value(key).id).isEmpty()
      noticesAbout(appId).isEmpty()
    when: "the feature value's lock is changed, and the shared strategy renamed, with both still on"
      def checking = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(io.featurehub.db.publish.CacheSourceFeatureGroupApi), updateFeatureApi)
      def fv = checking.getFeatureValueForEnvironment(env1.id, key, Opts.empty())
      checking.updateFeatureValueForEnvironment(env1.id, key, fv.locked(true), as(superPerson))
      appStrategies.updateStrategy(app1.id, appId, new UpdateApplicationRolloutStrategy().name("isaan ${ranName()}"), superuser, Opts.empty())
    then:
      notThrown(Exception)
      value(key).locked
    when: "the pattern is put in a new rule"
      appStrategies.updateStrategy(app1.id, appId, new UpdateApplicationRolloutStrategy()
        .attributes([regexRule(NOT_JS).id('omu')]), superuser, Opts.empty())
    then:
      thrown(RolloutStrategyValidator.UnsafeRegexException)
  }

  def "someone who last changed it and is an admin of its portfolio is told once, as an admin"() {
    given:
      def admins = groupSqlApi.getPortfolioAdminGroup(portfolio.id) ?:
        groupSqlApi.createGroup(portfolio.id, new CreateGroup().name(ranName()).admin(true), superPerson).id
      groupSqlApi.systemAddPersonsToGroup(admins, [ormDb.id], Opts.empty())
      commit()
      def appId = appStrategyWith(SLOW)
    when:
      job.disableAll()
    then:
      told(appId) == [null, portfolio.id, null]
      notifications.list(ormDb.id).count { it.subjectId == appId } == 1
  }

  def "the superuser the change is recorded as is looked up in the organisation"() {
    given:
      def state = [inside: false, lookedUpInside: null]
      def people = Mock(InternalPersonApi) {
        findSuperUserToBlame(_) >> { state.lookedUpInside = state.inside; dbSuperPerson }
      }
      def scoped = new UnsafeRegexStrategies(convertUtils, features, people, groups, notifications, publisher, messages) {
        @Override
        protected <T> T inOrganisation(UUID orgId, Function0<? extends T> work) {
          state.inside = true
          try {
            return work.invoke()
          } finally {
            state.inside = false
          }
        }
      }
      def key = featureWith(new RolloutStrategy().id('ling').name('lingling').value('kwong').attributes([regexRule(SLOW)]))
    when:
      scoped.disableAll()
    then:
      state.lookedUpInside == true
      value(key).whoUpdated.id == dbSuperPerson.id
  }

  /** the job, but it can't disable an application strategy */
  UnsafeRegexStrategies failingJob() {
    return new UnsafeRegexStrategies(convertUtils, features, Mock(InternalPersonApi), groups, notifications, publisher, messages) {
      @Override
      int disableApplicationStrategy(UUID orgId, UUID id, DbPerson blame) {
        throw new IllegalStateException('kwong pastry is closed')
      }
    }
  }

  ServiceLocator serverWith(UnsafeRegexStrategies unsafeRegexStrategies) {
    return Stub(ServiceLocator) {
      getService(Database) >> db
      getService(UnsafeRegexStrategies) >> unsafeRegexStrategies
    }
  }

  /** the row the migration makes for the job */
  void jobRow(boolean completed) {
    db.find(DbAfterMigrationJob).where().idEq(10).delete()
    def row = new DbAfterMigrationJob()
    row.id = 10
    row.jobName = 'disable-unsafe-regex-strategies'
    row.completed = completed
    db.save(row)
    // the server's start uses transactions of its own
    commit()
    db.currentTransaction()?.end()
  }

  boolean jobDone() {
    return db.find(DbAfterMigrationJob).where().idEq(10).eq('completed', true).exists()
  }

  def "a strategy that can't be disabled is left, the others and the job are still done, and the next start tries it again"() {
    given:
      def key = featureWith(new RolloutStrategy().id('ling').name('lingling').value('kwong').attributes([regexRule(SLOW)]))
      def appId = appStrategyWith(SLOW)
      jobRow(false)
    when: "the start that runs the job"
      new ComplexUpdateMigrations().startUp(serverWith(failingJob()))
    then: "the job is done, so the after-migration jobs after it aren't held up"
      jobDone()
      value(key).rolloutStrategies[0].disabled
      !fresh(DbApplicationRolloutStrategy, appId).strategy.disabled
    when: "the next start"
      def toldBefore = noticesAbout(value(key).id).size()
      new ComplexUpdateMigrations().startUp(serverWith(job))
    then:
      fresh(DbApplicationRolloutStrategy, appId).strategy.disabled
      told(appId) == [ormDb.id, portfolio.id, null]
      noticesAbout(value(key).id).size() == toldBefore
    cleanup:
      db.find(DbAfterMigrationJob).where().idEq(10).delete()
  }

  def "a strategy an older server turned on again after the job is turned off by the next start"() {
    given:
      def appId = appStrategyWith(SLOW)
      job.disableAll()
      def saved = fresh(DbApplicationRolloutStrategy, appId)
      saved.strategy.disabled = false
      saved.markAsDirty()
      saved.save()
      jobRow(true)
    when:
      new ComplexUpdateMigrations().startUp(serverWith(job))
    then:
      fresh(DbApplicationRolloutStrategy, appId).strategy.disabled
      noticesAbout(appId).size() == 3
    cleanup:
      db.find(DbAfterMigrationJob).where().idEq(10).delete()
  }

  def "with no superuser to record the change as, a shared strategy's is recorded as whoever last changed it, and a group's as the application's creator"() {
    given:
      def portId = portfolioStrategyWith(SLOW)
      def (groupId, featureId) = groupWith(SLOW)
      def people = Mock(InternalPersonApi) { findSuperUserToBlame(_) >> { throw new NoSuchElementException('no superusers') } }
      def noSuperuser = new UnsafeRegexStrategies(convertUtils, features, people, groups, notifications, publisher, messages)
    when:
      noSuperuser.disableAll()
    then:
      fresh(DbPortfolioRolloutStrategy, portId).strategy.disabled
      fresh(DbPortfolioRolloutStrategy, portId).whoChanged.id == ormDb.id
      fresh(DbFeatureGroup, groupId).strategies[0].disabled
      db.find(DbFeatureValue).where().eq('environment.id', env1.id).eq('feature.id', featureId).findOne().whoUpdated.id ==
        db.find(DbApplication, app1.id).whoCreated.id
  }

  def "someone who last changed it but is no longer in the portfolio isn't told"() {
    given:
      def appId = appStrategyWith(SLOW)
      db.find(DbGroupMember).where().eq('person.id', ormDb.id).findList().each { db.delete(it) }
      commit()
    when:
      job.disableAll()
    then:
      told(appId) == [null, portfolio.id, null]
  }

  def "only a group's first strategy is served, so a later one is turned off without telling anyone it was"() {
    given:
      def (groupId, featureId) = groupWith(SAFE)
      def group = fresh(DbFeatureGroup, groupId)
      def strategies = group.strategies
      strategies.add(new GroupRolloutStrategy().id('fiona').name('fiona').attributes([regexRule(SLOW)]))
      group.strategies = strategies
      group.markAsDirty()
      group.save()
      commit()
    when:
      job.disableAll()
    then:
      !fresh(DbFeatureGroup, groupId).strategies[0].disabled
      fresh(DbFeatureGroup, groupId).strategies[1].disabled
      noticesAbout(groupId).isEmpty()
  }

  def "the features page isn't given a group's strategy while it is turned off, as Edge isn't"() {
    given:
      def (groupId, featureId) = groupWith(SLOW)
      def api = new CacheSourceFeatureGroupSqlApi()
      def before = api.collectStrategiesFromEnvironmentsWithFeatures([env1.id], [featureId])
    when:
      job.disableAll()
    then:
      before*.featureGroupId == [groupId]
      api.collectStrategiesFromEnvironmentsWithFeatures([env1.id], [featureId]).isEmpty()
  }
}
