package io.featurehub.db.services

import io.ebean.Database
import io.ebean.PersistenceContextScope
import io.ebean.TxScope
import io.featurehub.db.api.EnvironmentPolicyApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbAfterMigrationJob
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentPolicy
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.utils.ComplexUpdateMigrations
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.EnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicyChangeType
import io.featurehub.mr.model.EnvironmentPolicyColour
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.UpdateEnvironment
import io.featurehub.mr.model.UpdateEnvironmentPolicy
import io.featurehub.mr.model.UpdateEnvironmentV2
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.RoleType
import org.apache.commons.lang3.RandomStringUtils
import org.glassfish.hk2.api.ServiceLocator

/**
 * A portfolio's environment policies: the three it starts with, how they are kept, how they decide the way a new feature's
 * values start in the environments that have them, and how they keep an environment's production flag.
 */
class EnvironmentPoliciesSpec extends Base2Spec {
  ApplicationSqlApi appApi
  EnvironmentSqlApi environmentSqlApi
  EnvironmentPolicySqlApi policyApi
  DbPortfolio portfolio
  DbApplication app
  Person orm

  def setup() {
    db.currentTransaction().commitAndContinue()
    appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, internalFeatureApi, featureMessagingPublisher)
    environmentSqlApi = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, internalFeatureApi,
      Mock(WebhookEncryptionService))
    policyApi = new EnvironmentPolicySqlApi(convertUtils)

    portfolio = newPortfolio("Omu and Co")
    app = newApp(portfolio, "always wonder")

    def ormPerson = new DbPerson.Builder().email(ranName() + "-orm@kornaphat.example").name("Orm Kornaphat").build()
    db.save(ormPerson)
    orm = convertUtils.toPerson(ormPerson)
    db.currentTransaction().commitAndContinue()
  }

  // the spec runs in a transaction of its own, which saves done in a new transaction (as environments are) can't
  // see until it is committed; a refused change ends it
  void commit() {
    if (db.currentTransaction() == null) {
      db.beginTransaction()
    } else {
      db.currentTransaction().commitAndContinue()
    }
  }

  DbPortfolio newPortfolio(String name) {
    def p = new DbPortfolio.Builder().name(name + " " + ranName()).whoCreated(dbSuperPerson)
      .organization(new QDbOrganization().findOne()).build()
    db.save(p)
    commit()
    return p
  }

  DbApplication newApp(DbPortfolio p, String name) {
    def a = new DbApplication.Builder().whoCreated(dbSuperPerson).portfolio(p).name(name + " " + ranName()).build()
    db.save(a)
    commit()
    return a
  }

  static String key(String prefix) {
    return prefix + "_" + RandomStringUtils.secure().nextAlphabetic(6).toUpperCase()
  }

  EnvironmentPolicy policy(String name, Map settings = [:], DbPortfolio p = portfolio) {
    try {
      return policyApi.create(p.id, new CreateEnvironmentPolicy(settings + [name: name]), superPerson)
    } finally {
      commit()
    }
  }

  UUID environment(String name, UUID policyId = null, DbApplication a = app) {
    try {
      return environmentSqlApi.create(new CreateEnvironment().name(name).description(name)
        .policyId(policyId), a.id, superPerson).id
    } finally {
      commit()
    }
  }

  EnvironmentPolicy update(EnvironmentPolicy policy, UpdateEnvironmentPolicy update, Person who = superPerson) {
    try {
      return policyApi.update(portfolio.id, policy.id, update.name(update.name ?: policy.name), who)
    } finally {
      commit()
    }
  }

  void delete(UUID policyId, long version, UUID replacementId = null) {
    try {
      policyApi.delete(portfolio.id, policyId, version, replacementId, superPerson)
    } finally {
      commit()
    }
  }

  void change(UUID envId, UpdateEnvironment update, Person who = superPerson) {
    try {
      environmentSqlApi.updateEnvironment(envId, update.version(dbEnv(envId).version), Opts.empty(), who)
    } finally {
      commit()
    }
  }

  // one of the portfolio's first three policies
  EnvironmentPolicy first(String name, DbPortfolio p = portfolio) {
    def found = policyApi.list(p.id, false).find { it.name == name }
    commit()
    return found
  }

  DbPortfolio dbPortfolio(UUID id) {
    def p = db.find(DbPortfolio, id)
    p.refresh()
    return p
  }

  DbEnvironment dbEnv(UUID id) {
    def env = db.find(DbEnvironment, id)
    env.refresh()
    return env
  }

  Feature createFeature(String key, FeatureValueType type, Person person = superPerson) {
    appApi.createApplicationFeature(app.id, new CreateFeature().key(key).name("Kwong Pastry").description("chago")
      .valueType(type), person, Opts.empty())
    return appApi.getApplicationFeatureByKey(app.id, key, Opts.empty())
  }

  DbFeatureValue value(UUID envId, String key) {
    return db.find(DbFeatureValue).where().eq("environment.id", envId).eq("feature.key", key).findOne()
  }

  def "a portfolio is made with its dev, test and production policies, each change recorded"() {
    given:
      def portfolios = new PortfolioSqlApi(db, convertUtils, archiveStrategy)
    when:
      def created = portfolios.createPortfolio(new CreatePortfolio().name("Omu " + ranName()).description("omu"),
        Opts.empty(), superPerson.id.id)
      commit()
      def policies = policyApi.list(created.id, false)
    then:
      policies.collect { [it.name, it.colour.name(), it.lockDefault, it.retireDefault, it.aiChanges, it.deleteWarning,
                          it.legacyProduction, it.originalProduction] } == [
        ["dev", "TEAL", false, false, true, true, false, false],
        ["production", "RED", true, false, false, true, true, true],
        ["test", "AMBER", true, false, true, true, false, false]]
      policies.every { policyApi.history(created.id, it.id, null, null).items*.changeType == [EnvironmentPolicyChangeType.CREATED] }
      policies.every { it.whoUpdated.id == superPerson.id.id }
      created.version == dbPortfolio(created.id).version
    and: "nothing that would go on saying how one started, once that is changed"
      policies.every { it.description == null }
  }

  def "a portfolio with no policies, as an older server makes one, gets its first three before anything is done with them: #how"() {
    given:
      assert dbPortfolio(portfolio.id).productionPolicy == null
    when:
      Throwable refused = null
      try {
        work.call(this)
      } catch (Throwable t) {
        refused = t
      }
      commit()
      def policies = policyApi.list(portfolio.id, false)
    then: "the production one is the original one, and AI assistants can't make changes"
      refused?.class == expected
      policies*.name == ["dev", "production", "test"] + extra
      with(policies.find { it.name == "production" }) { originalProduction && legacyProduction && !aiChanges && lockDefault }
    where:
      how                                 | work                                                                || expected                                         | extra
      "listing them"                      | { it.policyApi.list(it.portfolio.id, false) }                       || null                                             | []
      "making one called production"      | { it.policy("Production") }                                         || EnvironmentPolicyApi.DuplicatePolicyNameException | []
      "making another"                    | { it.policy("uni") }                                                || null                                             | ["uni"]
      "creating a production environment" | { it.environmentSqlApi.create(new CreateEnvironment().name("live")
        .description("ling").production(true), it.app.id, it.superPerson) }                                       || null                                             | []
  }

  def "a policy is created, changed and removed, and each change is in its history, which stays after it is removed"() {
    when:
      def created = policy("staging", [colour: EnvironmentPolicyColour.PINK])
      def updated = update(created, new UpdateEnvironmentPolicy().name("ling staging").description("lingling kwong")
        .lockDefault(true).retireDefault(true).aiChanges(false).deleteWarning(false).version(created.version), orm)
      delete(created.id, updated.version)
      def history = policyApi.history(portfolio.id, created.id, null, null)
    then:
      policyApi.get(portfolio.id, created.id, false) == null
      history.pagination.total == 3
      history.items*.changeType == [EnvironmentPolicyChangeType.DELETED, EnvironmentPolicyChangeType.UPDATED,
                                    EnvironmentPolicyChangeType.CREATED]
      history.items*.name == ["ling staging", "ling staging", "staging"]
      history.items*.colour.unique() == [EnvironmentPolicyColour.PINK]
      history.items*.lockDefault == [true, true, false]
      history.items*.retireDefault == [true, true, false]
      history.items*.aiChanges == [false, false, true]
      history.items*.deleteWarning == [false, false, true]
      history.items*.whoChanged*.id == [superPerson.id.id, orm.id.id, superPerson.id.id]
      updated.whoUpdated.id == orm.id.id
      !updated.originalProduction
  }

  def "a new policy has the dev policy's settings and the first colour not in use, where none is sent"() {
    when:
      def made = (1..9).collect { policy("fwend " + it) }
    then: "teal, amber and red are the first three policies', and slate is left until last"
      made*.colour*.name() == ["ORANGE", "GREEN", "BLUE", "VIOLET", "PINK", "BROWN", "SLATE", "SLATE", "SLATE"]
      made.every { !it.lockDefault && !it.retireDefault && it.aiChanges && it.deleteWarning && !it.legacyProduction }
  }

  def "a setting left out of a change stays as it is, and an empty description is removed"() {
    given:
      def isaan = policy("isaan", [description: "khon kaen", colour: EnvironmentPolicyColour.BROWN, lockDefault: true,
                                   retireDefault: true, aiChanges: false, deleteWarning: false, legacyProduction: true])
    when:
      def renamed = update(isaan, new UpdateEnvironmentPolicy().name("isaan two").version(isaan.version))
    then:
      with(renamed) {
        name == "isaan two" && description == "khon kaen" && colour == EnvironmentPolicyColour.BROWN && lockDefault &&
          retireDefault && !aiChanges && !deleteWarning && legacyProduction
      }
      update(renamed, new UpdateEnvironmentPolicy().description("").version(renamed.version)).description == null
  }

  def "a policy's name is unique in its portfolio, whatever its case, but another portfolio can use it"() {
    given:
      policy("Isaan")
    when:
      policy("ISAAN")
    then:
      thrown(EnvironmentPolicyApi.DuplicatePolicyNameException)
    and:
      policy("isaan", [:], newPortfolio("Kwong Pastry")).name == "isaan"
  }

  def "two policies made or renamed at once in a portfolio can't take the same name, whatever its case"() {
    given:
      def uni = policy("uni")
      EnvironmentPolicy second = null
    when: "this transaction makes a policy, and the other tries to #how before it is committed"
      policyApi.create(portfolio.id, new CreateEnvironmentPolicy().name("Always Wonder"), superPerson)
      def refused = whileThisCommits {
        second = how == "make one" ?
          policyApi.create(portfolio.id, new CreateEnvironmentPolicy().name("ALWAYS WONDER"), orm) :
          policyApi.update(portfolio.id, uni.id, new UpdateEnvironmentPolicy().name("always wonder")
            .version(uni.version), orm)
      }
    then: "it waited for this one, then found the name taken"
      second == null
      refused instanceof EnvironmentPolicyApi.DuplicatePolicyNameException
      policyApi.list(portfolio.id, false)*.name.findAll { it.equalsIgnoreCase("always wonder") } == ["Always Wonder"]
    where:
      how << ["make one", "rename one"]
  }

  def "a policy that has changed since the version sent isn't changed or removed"() {
    given:
      def created = policy("khon kaen")
      update(created, new UpdateEnvironmentPolicy().lockDefault(true).version(created.version))
    when:
      update(created, new UpdateEnvironmentPolicy().name("kohn kaen").version(created.version))
    then:
      thrown(OptimisticLockingException)
    when:
      delete(created.id, created.version)
    then:
      thrown(OptimisticLockingException)
      policyApi.get(portfolio.id, created.id, false).lockDefault
  }

  def "a policy of another portfolio can't be read, changed, removed, given to an environment or used as a replacement"() {
    given:
      def theirs = policy("tofu", [:], newPortfolio("Fwend"))
      def ours = policy("char-siu")
    expect:
      policyApi.get(portfolio.id, theirs.id, false) == null
      policyApi.list(portfolio.id, false).every { it.id != theirs.id }
    when:
      update(theirs, new UpdateEnvironmentPolicy().version(theirs.version))
    then:
      thrown(EnvironmentPolicyApi.PolicyNotFoundException)
    when:
      delete(theirs.id, theirs.version)
    then:
      thrown(EnvironmentPolicyApi.PolicyNotFoundException)
    when:
      environment("uni", theirs.id)
    then:
      thrown(EnvironmentPolicyApi.PolicyNotInPortfolioException)
    when:
      delete(ours.id, ours.version, theirs.id)
    then:
      thrown(EnvironmentPolicyApi.PolicyNotInPortfolioException)
    when: "it is its own replacement"
      delete(ours.id, ours.version, ours.id)
    then:
      thrown(EnvironmentPolicyApi.PolicyNotInPortfolioException)
      policyApi.get(portfolio.id, ours.id, false) != null
  }

  def "an environment has the policy it is given, or none, and is a production one when that has legacy production on"() {
    given:
      def eu = policy("eu")
      def prodEu = policy("prod-eu", [legacyProduction: true])
    when:
      def euId = environment("chago", eu.id)
      def prodId = environment("juad", prodEu.id)
      def noneId = environment("tofu")
      def read = { environmentSqlApi.get(it, Opts.opts(FillOpts.Details), superPerson) }
    then:
      !read(euId).production && read(euId).policy.id == eu.id
      read(prodId).production && read(prodId).policy.id == prodEu.id
      !read(noneId).production && read(noneId).policy == null
      policyApi.get(portfolio.id, eu.id, true).environments*.id == [euId]
    and: "it doesn't say who last changed the policy, as anyone who can see the environment can read it"
      read(euId).policy.whoUpdated == null
      policyApi.get(portfolio.id, eu.id, false).whoUpdated.id == superPerson.id.id
  }

  def "an environment created as a production one gets the original production policy, even once it is renamed"() {
    given:
      def original = first("production")
      update(original, new UpdateEnvironmentPolicy().name("live").version(original.version))
    when:
      def env = environmentSqlApi.create(new CreateEnvironment().name("production").description("ling")
        .production(true), app.id, superPerson)
    then:
      env.production
      env.policy.id == original.id && env.policy.name == "live" && env.policy.originalProduction
      policyApi.list(portfolio.id, false).size() == 3
  }

  def "production true gives the original production policy, false takes off one with legacy production, and a policy sent wins"() {
    given:
      def live = policy("live", [legacyProduction: true])
      def eu = policy("abu chicken")
      def original = first("production")
      def envId = environment("char-siu", live.id)
    when: "an update, such as a rename, says it is a production one, as it already is"
      change(envId, new UpdateEnvironment().name("ormkorn").production(true))
    then: "it keeps its policy"
      dbEnv(envId).policy.id == live.id
    when:
      change(envId, new UpdateEnvironment().production(false))
    then:
      dbEnv(envId).policy == null && !dbEnv(envId).productionEnvironment
    when:
      change(envId, new UpdateEnvironment().production(true), orm)
    then:
      dbEnv(envId).policy.id == original.id && dbEnv(envId).productionEnvironment
    when: "a policy is sent too, production is ignored"
      change(envId, new UpdateEnvironment().production(true).policyId(eu.id))
    then:
      dbEnv(envId).policy.id == eu.id && !dbEnv(envId).productionEnvironment
    when: "it isn't a production one, and is told so"
      change(envId, new UpdateEnvironment().production(false))
    then: "it keeps a policy that doesn't make it one"
      dbEnv(envId).policy.id == eu.id
    when: "nothing is sent"
      change(envId, new UpdateEnvironment().description("sirilak"))
    then:
      dbEnv(envId).policy.id == eu.id
    when: "its policy is removed, production is ignored"
      change(envId, new UpdateEnvironment().removePolicy(true).production(true))
    then:
      dbEnv(envId).policy == null && !dbEnv(envId).productionEnvironment
    when: "a policy is sent with removePolicy"
      change(envId, new UpdateEnvironment().removePolicy(true).policyId(live.id))
    then: "the policy wins"
      dbEnv(envId).policy.id == live.id && dbEnv(envId).productionEnvironment
  }

  def "the deprecated update sends back the environment it read, policy and all, and only its production field counts"() {
    given:
      def live = policy("live", [legacyProduction: true])
      def envId = environment("isaan", live.id)
      def read = environmentSqlApi.get(envId, Opts.opts(FillOpts.Details), superPerson)
    when:
      environmentSqlApi.update(envId, read.name("kwong pastry"), Opts.empty(), superPerson)
      commit()
    then:
      dbEnv(envId).policy.id == live.id
    when:
      read = environmentSqlApi.get(envId, Opts.opts(FillOpts.Details), superPerson)
      def updated = environmentSqlApi.update(envId, read.production(false), Opts.empty(), superPerson)
    then:
      !updated.production && updated.policy == null
      dbEnv(envId).policy == null
  }

  def "turning a policy's legacy production on or off changes its environments' production field at once"() {
    given:
      def live = policy("live")
      def envId = environment("isaan", live.id)
      def otherId = environment("khon kaen")
    when:
      def on = update(live, new UpdateEnvironmentPolicy().legacyProduction(true).version(live.version))
    then:
      dbEnv(envId).productionEnvironment
      !dbEnv(otherId).productionEnvironment
    when:
      update(on, new UpdateEnvironmentPolicy().legacyProduction(false).version(on.version))
    then:
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).policy.id == live.id
  }

  def "the original production policy can have legacy production turned off, and is still what production true gives"() {
    given:
      def original = first("production")
      def envId = environment("live", original.id)
      assert dbEnv(envId).productionEnvironment
    when:
      update(original, new UpdateEnvironmentPolicy().legacyProduction(false).version(original.version))
      def next = environmentSqlApi.create(new CreateEnvironment().name("next").description("orm").production(true),
        app.id, superPerson)
      commit()
    then:
      !dbEnv(envId).productionEnvironment
      !next.production
      next.policy.id == original.id
  }

  def "the original production policy can't be removed"() {
    given:
      def original = first("production")
      def envId = environment("production", original.id)
    when:
      delete(original.id, original.version, first("test").id)
    then:
      thrown(EnvironmentPolicyApi.ProductionPolicyCantBeRemovedException)
      dbPortfolio(portfolio.id).productionPolicy.id == original.id
      dbEnv(envId).policy.id == original.id && dbEnv(envId).productionEnvironment
  }

  def "a removed policy's environments get the replacement, or have none: #description"() {
    given:
      def old = policy("old", [legacyProduction: oldProduction])
      def replacement = policy("replacement", [legacyProduction: newProduction])
      def envId = environment("juad", old.id)
      def otherId = environment("chago", replacement.id)
      def before = dbEnv(otherId).version
    when:
      delete(old.id, old.version, replaced ? replacement.id : null)
    then:
      dbEnv(envId).policy?.id == (replaced ? replacement.id : null)
      dbEnv(envId).productionEnvironment == production
      dbEnv(envId).whoUpdated.id == superPerson.id.id
      dbEnv(otherId).version == before
    where:
      description                         | oldProduction | replaced | newProduction || production
      "production, to none"               | true          | false    | false         || false
      "not production, to none"           | false         | false    | false         || false
      "production, to one that isn't"     | true          | true     | false         || false
      "not production, to one that is"    | false         | true     | true          || true
  }
  // whether [other] comes to wait for a lock this transaction holds, as the database reports it
  boolean waitsForALock(Thread other) {
    def until = System.currentTimeMillis() + 10000
    while (System.currentTimeMillis() < until && other.isAlive()) {
      if (db.sqlQuery("select count(*) as waiting from information_schema.sessions where blocker_id is not null")
        .findOne().getInteger("waiting") > 0) {
        return true
      }
      Thread.sleep(10)
    }
    return false
  }

  // changed as an older server does, which knows only the flag
  void markProduction(UUID envId, boolean production) {
    def env = dbEnv(envId)
    env.productionEnvironment = production
    db.save(env)
    commit()
  }

  // runs [work] on another thread, against what this transaction holds, then commits this one once [work] is waiting
  // for one of its locks, so the two are known to have met
  Throwable whileThisCommits(Closure work) {
    Throwable failed = null
    def other = Thread.start {
      try {
        work()
      } catch (Throwable t) {
        failed = t
      }
    }
    assert waitsForALock(other)
    commit()
    other.join(10000)
    assert !other.isAlive()
    return failed
  }

  def "an edit that says nothing of policy or production leaves whether an environment is a production one: #description"() {
    given:
      def live = policy("live", [legacyProduction: true])
      def envId = environment("isaan", has ? live.id : null)
      markProduction(envId, production)
    when:
      change(envId, new UpdateEnvironment().description("sirilak"))
      environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(dbEnv(envId).version)
        .description("kornaphat"), Opts.empty(), superPerson)
      commit()
    then:
      dbEnv(envId).description == "kornaphat"
      dbEnv(envId).productionEnvironment == production
      dbEnv(envId).policy?.id == (has ? live.id : null)
    where:
      description                                        | has   | production
      "marked by an older server, with no policy yet"    | false | true
      "unmarked by an older server, still with a policy" | true  | false
      "with a policy, and marked"                        | true  | true
      "neither"                                          | false | false
  }

  def "an edit sent with an older version than the environment has is refused as a conflict, and changes nothing: #description"() {
    given: "an environment read at one version, then given a policy by someone else"
      def envId = environment("kohn kaen")
      def read = dbEnv(envId).version
      def test = first("test")
      change(envId, new UpdateEnvironment().policyId(test.id))
    when:
      environmentSqlApi.update(app.id, update.id(envId).version(read), Opts.empty(), orm)
    then:
      thrown(OptimisticLockingException)
    when:
      commit()
    then:
      dbEnv(envId).policy.id == test.id
      dbEnv(envId).description == "kohn kaen"
    where:
      description       | update
      "removing one"    | new UpdateEnvironmentV2().removePolicy(true)
      "a description"   | new UpdateEnvironmentV2().description("chago")
  }

  def "an environment given a policy while its legacy production is being turned on waits for it, and is a production one"() {
    given:
      def live = policy("live")
      def envId = environment("kohn kaen")
      def read = dbEnv(envId).version
    when:
      policyApi.update(portfolio.id, live.id, new UpdateEnvironmentPolicy().name("live").legacyProduction(true)
        .version(live.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(read).policyId(live.id), Opts.empty(), orm)
      }
    then:
      failed == null
      dbEnv(envId).policy.id == live.id
      dbEnv(envId).productionEnvironment
  }

  def "an environment edited while its policy's legacy production is being turned on is refused as a conflict: #description"() {
    given:
      def live = policy("live")
      def envId = environment("kohn kaen", live.id)
      def read = dbEnv(envId).version
    when:
      policyApi.update(portfolio.id, live.id, new UpdateEnvironmentPolicy().name("live").legacyProduction(true)
        .version(live.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.updateEnvironment(envId, update.version(read), Opts.empty(), orm)
      }
    then: "it has changed since it was read"
      failed instanceof OptimisticLockingException
      dbEnv(envId).productionEnvironment
      dbEnv(envId).policy.id == live.id
      dbEnv(envId).description == "kohn kaen"
    where:
      description          | update
      "a description"      | new UpdateEnvironment().description("chago")
      "removing it"        | new UpdateEnvironment().removePolicy(true)
      "not production"     | new UpdateEnvironment().production(false)
  }

  def "an environment told it is a production one while the policy that made it one stops doing so is refused as a conflict"() {
    given: "an environment an older server left not a production one, with a policy that has legacy production on"
      def live = policy("live", [legacyProduction: true])
      def envId = environment("kohn kaen", live.id)
      markProduction(envId, false)
      def read = dbEnv(envId).version
    when: "turning it off changes nothing of the environment, so its version doesn't show it"
      policyApi.update(portfolio.id, live.id, new UpdateEnvironmentPolicy().name("live").legacyProduction(false)
        .version(live.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(read).production(true)
          .description("abu chicken"), Opts.empty(), orm)
      }
    then:
      failed instanceof OptimisticLockingException
      dbEnv(envId).description == "kohn kaen"
      dbEnv(envId).policy.id == live.id
  }

  def "a policy removed while it is being #how is refused as not one of the portfolio's"() {
    given:
      def eu = policy("eu")
      def envId = environment("kohn kaen")
      def read = dbEnv(envId).version
    when:
      policyApi.delete(portfolio.id, eu.id, eu.version, null, superPerson)
      def failed = whileThisCommits {
        if (how == "given to an environment") {
          environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(read).policyId(eu.id), Opts.empty(), orm)
        } else {
          environmentSqlApi.create(new CreateEnvironment().name("staging").description("staging").policyId(eu.id),
            app.id, superPerson)
        }
      }
    then:
      failed instanceof EnvironmentPolicyApi.PolicyNotInPortfolioException
      dbEnv(envId).policy == null
    where:
      how << ["given to an environment", "given to a new environment"]
  }

  // a new environment, saved with no values yet, as it is when its values are about to be made, and the copy of it that
  // the request making it has
  DbEnvironment savedWithNoValues(UUID policyId) {
    def none = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi),
      Mock(WebhookEncryptionService))
    def envId = none.create(new CreateEnvironment().name("khon kaen " + ranName()).description("tofu").policyId(policyId),
      app.id, superPerson).id
    commit()
    def saved = db.find(DbEnvironment).setPersistenceContextScope(PersistenceContextScope.QUERY).where().idEq(envId).findOne()
    assert saved.policy?.id == policyId
    return saved
  }

  void makeValues(DbEnvironment saved, Feature feature) {
    db.beginTransaction(TxScope.requiresNew()).withCloseable { tx ->
      EnvironmentPolicies.INSTANCE.lockForNewValues(saved)
      internalFeatureApi.createMissingFeatureValues([db.find(DbApplicationFeature, feature.id)], saved, dbSuperPerson)
      tx.commit()
    }
  }

  def "a new environment's values start as its policy says when they are made, if that was changed once it was saved: #from to #to"() {
    given:
      def key = key("FWEND")
      def feature = createFeature(key, FeatureValueType.STRING)
      def ids = [locks: policy("isaan", [lockDefault: true]).id, unlocks: policy("uni").id, none: null]
      def saved = savedWithNoValues(ids[from])
      change(saved.id, ids[to] ? new UpdateEnvironment().policyId(ids[to]) : new UpdateEnvironment().removePolicy(true))
    when:
      makeValues(saved, feature)
    then:
      saved.policy?.id == ids[to]
      value(saved.id, key).locked == (to == "locks")
      dbEnv(saved.id).policy?.id == ids[to]
    where:
      from      | to
      "none"    | "locks"
      "unlocks" | "locks"
      "locks"   | "unlocks"
      "locks"   | "none"
  }

  def "a new environment's values start as the policy it is given while they wait for the one it had says: #to"() {
    given:
      def key = key("JUAD")
      def feature = createFeature(key, FeatureValueType.STRING)
      def had = policy("isaan", [lockDefault: to != "locks"])
      def next = to == "none" ? null : policy("uni", [lockDefault: to == "locks"])
      def saved = savedWithNoValues(had.id)
    when: "this transaction changes its policy, holding the lock of the one it had as a change does, and the other makes its values"
      db.find(DbEnvironmentPolicy).where().idEq(had.id).forUpdate().findOne()
      db.sqlUpdate("update fh_environment set fk_env_policy_id = :policy where id = :env")
        .setParameter("policy", next?.id).setParameter("env", saved.id).execute()
      def failed = whileThisCommits { makeValues(saved, feature) }
    then:
      failed == null
      saved.policy?.id == next?.id
      value(saved.id, key).locked == (to == "locks")
    where:
      to << ["none", "locks", "unlocks"]
  }

  def "a policy changed while a new environment's values are made waits for them, so they start as it said"() {
    given:
      def key = key("CHAR_SIU")
      createFeature(key, FeatureValueType.STRING)
      def eu = policy("eu")
      Thread changing = null
      boolean waited = false
      def making = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi) {
        createMissingFeatureValues(_ as Collection, _ as DbEnvironment, _ as DbPerson) >> { Collection features, DbEnvironment env, DbPerson who ->
          changing = Thread.start {
            policyApi.update(portfolio.id, eu.id, new UpdateEnvironmentPolicy().name("eu").lockDefault(true)
              .version(eu.version), superPerson)
          }
          waited = waitsForALock(changing)
          return internalFeatureApi.createMissingFeatureValues(features, env, who)
        }
      }, Mock(WebhookEncryptionService))
    when:
      def envId = making.create(new CreateEnvironment().name("khon kaen").description("sirilak").policyId(eu.id), app.id,
        superPerson).id
      changing.join(10000)
      commit()
    then:
      waited
      !value(envId, key).locked
      db.find(DbEnvironmentPolicy).setPersistenceContextScope(PersistenceContextScope.QUERY).where().idEq(eu.id).findOne()
        .lockDefault
  }

  def "a new environment given a policy while its values are made is answered, and published, as it is stored"() {
    given:
      def live = policy("live", [legacyProduction: true])
      def cache = Mock(CacheSource)
      def values = Mock(InternalFeatureApi)
      def creating = new EnvironmentSqlApi(db, convertUtils, cache, archiveStrategy, values, Mock(WebhookEncryptionService))
      def published = null
      UUID id = null
      Throwable refused = null
      Thread giving = null
    when: "someone gives it one once it is saved with none, which nothing makes wait"
      def created = creating.create(new CreateEnvironment().name("khon kaen").description("tofu"), app.id, superPerson)
    then:
      1 * values.createMissingFeatureValues(_, _, _) >> { features, DbEnvironment env, who ->
        id = env.id
        giving = Thread.start {
          try {
            environmentSqlApi.updateEnvironment(id, new UpdateEnvironment().version(env.version).policyId(live.id),
              Opts.empty(), superPerson)
          } catch (Throwable t) {
            refused = t
          }
        }
        giving.join(10000)
        return []
      }
      1 * cache.updateEnvironment(_, _) >> { DbEnvironment env, action -> published = env }
    and:
      refused == null
      created.policy.id == live.id
      created.production
      created.version == dbEnv(created.id).version
      published.productionEnvironment
      published.version == created.version
  }

  def "the history of a portfolio that doesn't exist is null, and of a policy it never had is empty"() {
    expect:
      policyApi.history(UUID.randomUUID(), UUID.randomUUID(), null, null) == null
      policyApi.history(portfolio.id, UUID.randomUUID(), null, null).items.isEmpty()
  }

  def "a page of history too far on to count to is empty, not the first page again"() {
    given:
      def chago = policy("chago")
    when:
      def history = policyApi.history(portfolio.id, chago.id, 20, 1073741824)
    then:
      history.items.isEmpty()
      history.pagination.total == 1
      history.pagination.page == 1073741824
      policyApi.history(portfolio.id, chago.id, 20, 0).items.size() == 1
  }

  def "a new #type feature starts as the environment's policy says, whatever its type: #settings"() {
    given:
      def before = key("KORNAPHAT")
      createFeature(before, type)
      commit()
      def envId = environment("ling", settings == null ? null : policy("ling", settings).id)
      def after = key("FIONA")
    when:
      createFeature(after, type)
    then: "both one that was there when the environment was made, and one made since"
      [before, after].every { value(envId, it).locked == (settings?.lockDefault == true) }
      [before, after].every { value(envId, it).retired == (settings?.retireDefault == true) }
    where:
      [type, settings] << [FeatureValueType.values().toList(),
                           [null, [lockDefault: false], [lockDefault: true], [retireDefault: true],
                            [lockDefault: true, retireDefault: true]]].combinations()
  }

  def "someone who can create a feature gets the policy's defaults where they have no permission to lock or retire"() {
    given: "orm has no roles in the environment"
      def envId = environment("production", policy("ling", [lockDefault: true, retireDefault: true]).id)
      def key = key("ORMKORN")
    when:
      createFeature(key, FeatureValueType.STRING, orm)
    then:
      with(value(envId, key)) { locked && retired && whoUpdated.id == orm.id.id }
  }

  FeatureSqlApi features() {
    return new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi),
      new UpdateFeatureApiImpl(convertUtils, Mock(CacheSource), featureMessagingPublisher))
  }

  PersonFeaturePermission everything() {
    return new PersonFeaturePermission.Builder().person(superPerson)
      .roles(RoleType.values().toList().toSet()).appRoles(ApplicationRoleType.values().toList().toSet()).build()
  }

  def "a first value sent with no version replaces one that is still as its environment's policy made it"() {
    given:
      def envId = environment("kohn kaen", policy("ling", [lockDefault: true, retireDefault: true]).id)
      def key = key("FWEND")
      createFeature(key, FeatureValueType.STRING)
      commit()
    when:
      features().createFeatureValueForEnvironment(envId, key,
        new FeatureValue().key(key).locked(false).retired(false).valueString("abu chicken"), everything())
    then:
      with(value(envId, key)) { defaultValue == "abu chicken" && !locked && !retired }
  }

  def "once a policy says something else of new values, a first value sent with no version is #outcome when the value was made #made"() {
    given:
      def isaan = policy("isaan", before)
      def envId = environment("khon kaen", isaan.id)
      def key = key("LINGORM")
      createFeature(key, FeatureValueType.STRING)
      commit()
      update(isaan, new UpdateEnvironmentPolicy(after).version(isaan.version))
    when:
      Throwable failed = null
      try {
        features().createFeatureValueForEnvironment(envId, key,
          new FeatureValue().key(key).locked(false).retired(false).valueString("abu chicken"), everything())
      } catch (OptimisticLockingException e) {
        failed = e
      }
      commit()
    then: "one unlocked and not retired holds nothing someone could have set, so it is taken; one the policy locked or retired is not"
      (failed != null) == conflict
      value(envId, key).defaultValue == (conflict ? null : "abu chicken")
    when: "the client reads the value, and sends its version"
      def read = features().getFeatureValueForEnvironment(envId, key, Opts.empty())
      features().createFeatureValueForEnvironment(envId, key, new FeatureValue().key(key).version(read.version).id(read.id)
        .locked(false).retired(false).valueString("char-siu"), everything())
    then:
      value(envId, key).defaultValue == "char-siu"
    where:
      made                        | before                | after                  || conflict
      "unlocked, then locks"      | [lockDefault: false]  | [lockDefault: true]    || false
      "not retired, then retires" | [retireDefault: false] | [retireDefault: true] || false
      "retired, then doesn't"     | [retireDefault: true] | [retireDefault: false] || true
      "locked, then unlocks"      | [lockDefault: true]   | [lockDefault: false]   || true
      outcome = conflict ? "a conflict" : "taken"
  }

  def "changing a policy, or which one an environment has, changes no value that exists"() {
    given:
      def ling = policy("ling")
      def envId = environment("always wonder", ling.id)
      def key = key("JUAD")
      createFeature(key, FeatureValueType.STRING)
      def before = value(envId, key).version
    when:
      update(ling, new UpdateEnvironmentPolicy().lockDefault(true).retireDefault(true).version(ling.version))
      change(envId, new UpdateEnvironment().production(true))
    then:
      with(value(envId, key)) { !locked && !retired && version == before }
  }

  // marked production as the data was before policies, or as an older server leaves it
  UUID markedProduction(String name, DbApplication a = app, UUID policyId = null) {
    def id = environment(name, policyId, a)
    markProduction(id, true)
    return id
  }

  EnvironmentPolicyBackfill backfillBy(DbPerson person) {
    return new EnvironmentPolicyBackfill(convertUtils, Mock(InternalPersonApi) { findSuperUserToBlame(_) >> person })
  }

  def "the upgrade gives every portfolio its three policies, and only its production environments one of them"() {
    given: "environments as they were before there were policies, and a portfolio with no applications"
      def prod = environment("production")
      def dev = environment("dev")
      def empty = newPortfolio("Fwend")
      def key = key("UNI")
      createFeature(key, FeatureValueType.STRING)
      markProduction(prod, true)
      def before = value(prod, key).version
      def irina = new DbPerson.Builder().email(ranName() + "-irina@omu.example").name("Irina").build()
      db.save(irina)
      commit()
    when:
      backfillBy(irina).backfill()
      commit()
      def policies = { DbPortfolio p -> db.find(DbEnvironmentPolicy).where().eq("portfolio.id", p.id).orderBy("name").findList() }
    then:
      [portfolio, empty].every { p ->
        policies(p).collect { [it.name, it.colour.name(), it.lockDefault, it.retireDefault, it.aiChanges, it.deleteWarning, it.legacyProduction] } == [
          ["dev", "TEAL", false, false, true, true, false],
          ["production", "RED", true, false, false, true, true],
          ["test", "AMBER", true, false, true, true, false]] &&
          policies(p)*.whoCreated*.id.unique() == [irina.id] &&
          dbPortfolio(p.id).productionPolicy.id == policies(p)[1].id
      }
      dbEnv(prod).policy.id == dbPortfolio(portfolio.id).productionPolicy.id
      environmentSqlApi.get(prod, Opts.empty(), superPerson).production
      dbEnv(dev).policy == null && !dbEnv(dev).productionEnvironment
      with(value(prod, key)) { version == before && !locked }
    when: "the original is renamed, and it runs again"
      def original = first("production")
      update(original, new UpdateEnvironmentPolicy().name("live").version(original.version))
      def changed = backfillBy(irina).backfill()
    then: "nothing more is made"
      changed == 0
      policies(portfolio)*.name == ["dev", "live", "test"]
  }

  def "an edit of an environment read before the upgrade gave it a policy is refused as a conflict"() {
    given:
      def prod = markedProduction("production")
      def read = dbEnv(prod).version
    when:
      backfillBy(dbSuperPerson).backfill()
      commit()
      environmentSqlApi.updateEnvironment(prod, new UpdateEnvironment().version(read).production(false), Opts.empty(), orm)
    then:
      thrown(OptimisticLockingException)
      dbEnv(prod).productionEnvironment
      dbEnv(prod).policy.id == dbPortfolio(portfolio.id).productionPolicy.id
  }

  def "a portfolio the upgrade can't do is done on a later start, the others still are, and a person's choice before then is kept"() {
    given:
      def failing = markedProduction("production")
      def chosen = markedProduction("staging")
      def other = newPortfolio("Kornaphat")
      def otherProd = markedProduction("live", newApp(other, "keep silent"))
      def fails = new EnvironmentPolicyBackfill(convertUtils,
        Mock(InternalPersonApi) { findSuperUserToBlame(_) >> dbSuperPerson }) {
        @Override
        boolean backfillPortfolio(UUID portfolioId, Map<UUID, DbPerson> blame) {
          if (portfolioId == portfolio.id) throw new IllegalStateException("isaan is unreachable")
          return super.backfillPortfolio(portfolioId, blame)
        }
      }
    when:
      fails.backfill()
      commit()
    then: "it doesn't fail the job, so the jobs after it still run"
      notThrown(Exception)
      dbEnv(otherProd).policy.id == dbPortfolio(other.id).productionPolicy.id
      dbEnv(failing).policy == null
      dbPortfolio(portfolio.id).productionPolicy == null
    when: "someone chooses a policy for one of its environments, and says another is not a production one, before the next start"
      def test = first("test")
      change(chosen, how == "a policy" ? new UpdateEnvironment().policyId(test.id) :
        how == "none" ? new UpdateEnvironment().removePolicy(true) : new UpdateEnvironment().production(false))
      backfillBy(dbSuperPerson).backfill()
      commit()
    then: "their choice stays, and the one they left is given the production policy"
      dbEnv(chosen).policy?.id == (how == "a policy" ? test.id : null)
      !dbEnv(chosen).productionEnvironment
      dbEnv(failing).policy.id == dbPortfolio(portfolio.id).productionPolicy.id
    where:
      how << ["a policy", "none", "not production"]
  }

  def "once the job is done, later starts do what an older server made since"() {
    given: "the job is done"
      def job = new DbAfterMigrationJob()
      job.id = 8
      job.jobName = "environment-policies"
      job.completed = true
      db.save(job)
      def test = first("test")
    and: "an older server makes a portfolio, and marks production one environment with no policy and one with test"
      def other = newPortfolio("Sirilak")
      def none = markedProduction("live", newApp(other, "keep silent"))
      def hasTest = markedProduction("staging", app, test.id)
      def server = Stub(ServiceLocator) {
        getService(Database) >> db
        getService(EnvironmentPolicyBackfill) >> backfillBy(dbSuperPerson)
      }
    when:
      new ComplexUpdateMigrations().startUp(server)
      commit()
    then:
      dbEnv(none).policy.id == dbPortfolio(other.id).productionPolicy.id
      dbEnv(hasTest).policy.id == dbPortfolio(portfolio.id).productionPolicy.id
      db.find(DbEnvironmentPolicy).where().eq("portfolio.id", other.id).findCount() == 3
    cleanup:
      db.find(DbAfterMigrationJob).where().idEq(8).delete()
  }

  def "a new feature starts locked in an environment marked production that is still to be given its policy: #description"() {
    given:
      def dev = first("dev")
      def waiting = markedProduction("khon kaen", app, has ? dev.id : null)
      def other = environment("isaan", dev.id)
    when:
      def name = key("WAITING")
      appApi.createApplicationFeature(app.id, new CreateFeature().key(name).name(name).valueType(type), superPerson, Opts.empty())
      commit()
    then:
      value(waiting, name).locked
      !value(other, name).locked
    where:
      description                       | has   | type
      "with no policy"                  | false | FeatureValueType.BOOLEAN
      "with a policy that isn't one"    | true  | FeatureValueType.STRING
  }

  def "a later start leaves alone the environments of a policy a person has since changed or removed: #description"() {
    given:
      def live = policy("live", [legacyProduction: true])
      def envId = environment("kohn kaen", live.id)
      backfillBy(dbSuperPerson).backfill()
      commit()
    when:
      if (removed) {
        delete(live.id, live.version)
      } else {
        update(live, new UpdateEnvironmentPolicy().legacyProduction(false).version(live.version))
      }
      def version = dbEnv(envId).version
      backfillBy(dbSuperPerson).backfill()
      commit()
    then:
      dbEnv(envId).policy?.id == (removed ? null : live.id)
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).version == version
    where:
      description                     | removed
      "its legacy production is off"  | false
      "it is removed"                 | true
  }

  def "an environment marked production by an older server, whose original policy no longer has legacy production, is done once"() {
    given:
      def original = first("production")
      update(original, new UpdateEnvironmentPolicy().legacyProduction(false).version(original.version))
      def envId = markedProduction("live")
    when:
      backfillBy(dbSuperPerson).backfill()
      commit()
    then:
      dbEnv(envId).policy.id == original.id
      !dbEnv(envId).productionEnvironment
      backfillBy(dbSuperPerson).backfill() == 0
  }
}
