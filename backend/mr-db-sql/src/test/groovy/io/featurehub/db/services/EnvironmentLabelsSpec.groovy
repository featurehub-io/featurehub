package io.featurehub.db.services

import io.ebean.Database
import io.featurehub.db.api.EnvironmentLabelApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbAfterMigrationJob
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentLabel
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.utils.ComplexUpdateMigrations
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateEnvironmentLabel
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.EnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabelChangeType
import io.featurehub.mr.model.EnvironmentLabelMcpWrites
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.UpdateEnvironment
import io.featurehub.mr.model.UpdateEnvironmentLabel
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
 * A portfolio's environment labels: how they are kept, how they decide the way a new feature's values start in the
 * environments that have them, and how they keep an environment's production flag.
 */
class EnvironmentLabelsSpec extends Base2Spec {
  ApplicationSqlApi appApi
  EnvironmentSqlApi environmentSqlApi
  EnvironmentLabelSqlApi labelApi
  DbPortfolio portfolio
  DbApplication app
  Person orm

  def setup() {
    db.currentTransaction().commitAndContinue()
    appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, internalFeatureApi, featureMessagingPublisher)
    environmentSqlApi = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, internalFeatureApi,
      Mock(WebhookEncryptionService))
    labelApi = new EnvironmentLabelSqlApi(convertUtils)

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

  EnvironmentLabel label(String name, Boolean lock, Boolean retire, boolean production = false, DbPortfolio p = portfolio) {
    try {
      return labelApi.create(p.id, new CreateEnvironmentLabel().name(name).lockDefault(lock).retireDefault(retire)
        .shownAsProduction(production), superPerson)
    } finally {
      commit()
    }
  }

  UUID environment(String name, List<EnvironmentLabel> labels, DbApplication a = app) {
    try {
      return environmentSqlApi.create(new CreateEnvironment().name(name).description(name)
        .labels(labels*.id), a.id, superPerson).id
    } finally {
      commit()
    }
  }

  EnvironmentLabel update(EnvironmentLabel label, UpdateEnvironmentLabel update, Person who = superPerson) {
    try {
      return labelApi.update(portfolio.id, label.id, update, who)
    } finally {
      commit()
    }
  }

  void delete(UUID labelId, long version) {
    try {
      labelApi.delete(portfolio.id, labelId, version, superPerson)
    } finally {
      commit()
    }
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

  def "a label is created, changed and removed, and each change is in its history, which stays after it is removed"() {
    when:
      def created = labelApi.create(portfolio.id, new CreateEnvironmentLabel().name("staging")
        .mcpWrites(EnvironmentLabelMcpWrites.DENY), superPerson)
      commit()
      def updated = update(created, new UpdateEnvironmentLabel().name("ling staging")
        .description("lingling kwong").lockDefault(true).retireDefault(false).shownAsProduction(false)
        .mcpWrites(EnvironmentLabelMcpWrites.CONFIRM).version(created.version), orm)
      delete(created.id, updated.version)
      def history = labelApi.history(portfolio.id, created.id, null, null)
    then:
      labelApi.get(portfolio.id, created.id, false) == null
      history.pagination.total == 3
      history.items*.changeType == [EnvironmentLabelChangeType.DELETED, EnvironmentLabelChangeType.UPDATED,
                                    EnvironmentLabelChangeType.CREATED]
      history.items*.name == ["ling staging", "ling staging", "staging"]
      history.items*.lockDefault == [true, true, null]
      history.items*.mcpWrites == [EnvironmentLabelMcpWrites.CONFIRM, EnvironmentLabelMcpWrites.CONFIRM,
                                   EnvironmentLabelMcpWrites.DENY]
      created.mcpWrites == EnvironmentLabelMcpWrites.DENY
      history.items*.whoChanged*.id == [superPerson.id.id, orm.id.id, superPerson.id.id]
      with(updated) {
        name == "ling staging" && description == "lingling kwong" && lockDefault && retireDefault == false &&
          !shownAsProduction && !builtInProduction && whoUpdated.id == orm.id.id &&
          mcpWrites == EnvironmentLabelMcpWrites.CONFIRM
      }
  }

  def "a label's name is unique in its portfolio, whatever its case, but another portfolio can use it"() {
    given:
      label("Isaan", true, null)
    when:
      label("ISAAN", null, null)
    then:
      thrown(EnvironmentLabelApi.DuplicateLabelNameException)
    and:
      label("isaan", null, null, false, newPortfolio("Kwong Pastry")).name == "isaan"
  }

  def "two labels made or renamed at once in a portfolio can't take the same name, whatever its case"() {
    given:
      def uni = label("uni", null, null)
      EnvironmentLabel second = null
      Throwable refused = null
    when: "this transaction makes a label, and the other tries to #how before it is committed"
      labelApi.create(portfolio.id, new CreateEnvironmentLabel().name("Always Wonder"), superPerson)
      def other = Thread.start {
        try {
          second = how == "make one" ?
            labelApi.create(portfolio.id, new CreateEnvironmentLabel().name("ALWAYS WONDER"), orm) :
            labelApi.update(portfolio.id, uni.id, new UpdateEnvironmentLabel().name("always wonder")
              .version(uni.version), orm)
        } catch (Throwable t) {
          refused = t
        }
      }
      def waited = waitsForALock(other)
      commit()
      other.join(10000)
    then: "it waited for this one, then found the name taken"
      waited
      second == null
      refused instanceof EnvironmentLabelApi.DuplicateLabelNameException
      labelApi.list(portfolio.id, false)*.name.findAll { it.equalsIgnoreCase("always wonder") } == ["Always Wonder"]
    where:
      how << ["make one", "rename one"]
  }

  def "a label that has changed since the version sent isn't changed or removed"() {
    given:
      def created = label("khon kaen", null, null)
      update(created, new UpdateEnvironmentLabel().name("khon kaen").lockDefault(true)
        .version(created.version), superPerson)
    when:
      update(created, new UpdateEnvironmentLabel().name("kohn kaen").version(created.version),
        superPerson)
    then:
      thrown(OptimisticLockingException)
    when:
      delete(created.id, created.version)
    then:
      thrown(OptimisticLockingException)
      labelApi.get(portfolio.id, created.id, false).lockDefault
  }

  def "a label of another portfolio can't be read, changed, removed or given to an environment"() {
    given:
      def other = newPortfolio("Fwend")
      def theirs = label("tofu", true, true, false, other)
    expect:
      labelApi.get(portfolio.id, theirs.id, false) == null
      labelApi.list(portfolio.id, false).every { it.id != theirs.id }
    when:
      update(theirs, new UpdateEnvironmentLabel().name("tofu").version(theirs.version), superPerson)
    then:
      thrown(EnvironmentLabelApi.LabelNotFoundException)
    when:
      delete(theirs.id, theirs.version)
    then:
      thrown(EnvironmentLabelApi.LabelNotFoundException)
    when:
      environment("uni", [theirs])
    then:
      thrown(EnvironmentLabelApi.LabelNotInPortfolioException)
  }

  def "an environment has the labels it is given, and is a production one when one of them is shown as production"() {
    given:
      def info = label("eu", null, null)
      def prodEu = label("prod-eu", true, null, true)
    when:
      def euId = environment("chago", [info])
      def prodId = environment("juad", [info, prodEu])
      def env = environmentSqlApi.get(prodId, Opts.opts(FillOpts.Details), superPerson)
    then:
      !dbEnv(euId).productionEnvironment
      dbEnv(prodId).productionEnvironment
      env.production
      env.labels*.name == ["eu", "prod-eu"]
      labelApi.get(portfolio.id, info.id, true).environments*.id.sort() == [euId, prodId].sort()
  }

  def "an environment created as a production one gets the portfolio's production label, made the first time it's needed"() {
    when:
      def first = environmentSqlApi.create(new CreateEnvironment().name("production").description("ling")
        .production(true), app.id, superPerson)
      def second = environmentSqlApi.create(new CreateEnvironment().name("live").description("orm")
        .production(true), newApp(portfolio, "keep silent").id, superPerson)
      def labels = labelApi.list(portfolio.id, false)
    then: "one label, locked and not retired, shown as production, and recorded as the portfolio's"
      labels.size() == 1
      with(labels[0]) {
        name == "production" && lockDefault && retireDefault == false && shownAsProduction && builtInProduction &&
          mcpWrites == null
      }
      first.production && second.production
      first.labels[0].builtInProduction && second.labels[0].builtInProduction
      first.labels*.id == [labels[0].id]
      second.labels*.id == [labels[0].id]
      dbPortfolio(portfolio.id).productionLabel.id == labels[0].id
      labelApi.history(portfolio.id, labels[0].id, null, null).items*.whoChanged*.id == [superPerson.id.id]
  }

  def "a portfolio saved by someone else since it was read is still given its production label, and keeps their change"() {
    given:
      def read = db.find(DbPortfolio, portfolio.id)
      read.refresh()
      db.sqlUpdate("update fh_portfolio set description = :d, version = version + 1 where id = :id")
        .setParameter("d", "kwong pastry").setParameter("id", portfolio.id).execute()
      commit()
    when:
      def made = EnvironmentLabels.INSTANCE.productionLabel(read, dbSuperPerson, null)
      commit()
    then:
      with(dbPortfolio(portfolio.id)) { productionLabel.id == made.id && description == "kwong pastry" }
    and: "the one read knows of it"
      read.productionLabel.id == made.id
      read.description == "kwong pastry"
  }

  def "an environment's labels don't say who last changed them, as anyone who can see the environment can read them"() {
    given:
      def eu = label("eu", null, null)
      def envId = environment("tofu", [eu])
    expect:
      environmentSqlApi.get(envId, Opts.opts(FillOpts.Details), superPerson).labels*.whoUpdated == [null]
      labelApi.get(portfolio.id, eu.id, false).whoUpdated.id == superPerson.id.id
  }

  def "setting production on an update adds the production label, unsetting it takes off every label shown as production, and labels sent win"() {
    given:
      def prodEu = label("prod-eu", null, null, true)
      def info = label("abu chicken", null, null)
      def envId = environment("char-siu", [prodEu, info])
    when: "production is set false"
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().production(false).version(dbEnv(envId).version),
        Opts.empty(), orm)
    then: "the labels shown as production are taken off"
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.id == [info.id]
    when: "production is set true"
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().production(true).version(dbEnv(envId).version),
        Opts.empty(), orm)
    then: "it gets the portfolio's production label, made in orm's name"
      dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.name.sort() == ["abu chicken", "production"]
      dbPortfolio(portfolio.id).productionLabel.whoCreated.id == orm.id.id
    when: "labels are sent too, production is ignored"
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().production(true).labels([info.id])
        .version(dbEnv(envId).version), Opts.empty(), orm)
    then:
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.id == [info.id]
    when: "neither is sent, the labels stay"
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().description("sirilak")
        .version(dbEnv(envId).version), Opts.empty(), orm)
    then:
      dbEnv(envId).labels*.id == [info.id]
  }

  def "an update saying a production environment is one, as a rename sends, leaves its labels as they are"() {
    given: "an environment that is a production one only through a label of its own, which doesn't lock"
      def live = label("live", false, null, true)
      def envId = environment("isaan", [live])
      assert dbEnv(envId).productionEnvironment
    when: "an update renames it, still saying it is a production one"
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().name("khon kaen").production(true)
        .version(dbEnv(envId).version), Opts.empty(), orm)
    then: "it keeps just its own label, and the portfolio has no production label made for it"
      dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.id == [live.id]
      dbPortfolio(portfolio.id).productionLabel == null
    when: "the deprecated update sends back the environment it read, which says it is a production one"
      def read = environmentSqlApi.get(envId, Opts.opts(FillOpts.Details), superPerson)
      environmentSqlApi.update(envId, read.name("kwong pastry"), Opts.empty(), superPerson)
    then:
      dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.id == [live.id]
      dbPortfolio(portfolio.id).productionLabel == null
  }

  def "an update that sends back the environment it read, labels and all, still changes whether it is a production one"() {
    given:
      def info = label("ling", null, null)
      def envId = environmentSqlApi.create(new CreateEnvironment().name("production").description("orm")
        .production(true).labels(null), app.id, superPerson).id
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().labels([info.id, dbPortfolio(portfolio.id).productionLabel.id])
        .version(dbEnv(envId).version), Opts.empty(), superPerson)
      def read = environmentSqlApi.get(envId, Opts.opts(FillOpts.Details), superPerson)
      assert read.production && read.labels.size() == 2
    when:
      def updated = environmentSqlApi.update(envId, read.production(false), Opts.empty(), superPerson)
    then:
      !updated.production
      dbEnv(envId).labels*.id == [info.id]
  }

  def "a label shown as production, or not, or removed, changes its environments' production flag at once"() {
    given:
      def live = label("live", null, null)
      def envId = environment("isaan", [live])
      def otherId = environment("khon kaen", [])
    when:
      def updated = update(live, new UpdateEnvironmentLabel().name("live").shownAsProduction(true)
        .version(live.version), superPerson)
    then:
      dbEnv(envId).productionEnvironment
      !dbEnv(otherId).productionEnvironment
    when:
      delete(live.id, updated.version)
    then:
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).labels.isEmpty()
  }

  def "removing a label gives a new version only to the environments it was making production ones"() {
    given:
      def prodEu = label("prod-eu", null, null, true)
      def live = label("live", null, null, true)
      def info = label("uni", null, null)
      def onlyThis = environment("juad", [prodEu, info])
      def anotherToo = environment("chago", [prodEu, live])
      def before = [onlyThis, anotherToo].collectEntries { [it, dbEnv(it).version] }
    when: "one that is there for information only is removed"
      delete(info.id, info.version)
    then: "an edit of its environment by someone who read it before is not a conflict"
      dbEnv(onlyThis).version == before[onlyThis]
      dbEnv(onlyThis).labels*.id == [prodEu.id]
      environmentSqlApi.updateEnvironment(onlyThis, new UpdateEnvironment().description("sirilak").version(before[onlyThis]),
        Opts.empty(), orm)
      dbEnv(onlyThis).description == "sirilak"
    when: "one shown as production is removed"
      commit()
      def edited = dbEnv(onlyThis).version
      delete(prodEu.id, prodEu.version)
    then: "only the one that is no longer a production one is changed"
      dbEnv(onlyThis).version > edited
      !dbEnv(onlyThis).productionEnvironment
      dbEnv(onlyThis).labels.isEmpty()
      dbEnv(anotherToo).version == before[anotherToo]
      dbEnv(anotherToo).productionEnvironment
      dbEnv(anotherToo).labels*.id == [live.id]
  }

  def "an environment given a label while it is being made shown as production waits for it, and is a production one"() {
    given:
      def live = label("live", null, null)
      def envId = environment("kohn kaen", [])
      def read = environmentSqlApi.get(envId, Opts.empty(), superPerson)
      Throwable failed = null
    when: "this transaction makes the label shown as production, and the other gives it to the environment before it is committed"
      labelApi.update(portfolio.id, live.id, new UpdateEnvironmentLabel().name("live").shownAsProduction(true)
        .version(live.version), superPerson)
      def other = Thread.start {
        try {
          environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(read.version).labels([live.id]),
            Opts.empty(), orm)
        } catch (Throwable t) {
          failed = t
        }
      }
      def waited = waitsForALock(other)
      commit()
      other.join(10000)
    then: "it waited for the label, then saw it shown as production"
      waited
      failed == null
      dbEnv(envId).labels*.id == [live.id]
      dbEnv(envId).productionEnvironment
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

  def "an edit that says nothing of labels or production leaves whether an environment is a production one: #description"() {
    given:
      def live = label("live", null, null, true)
      def envId = environment("isaan", labelled ? [live] : [])
      markProduction(envId, production)
    when:
      def saved = environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(dbEnv(envId).version)
        .description("sirilak"), Opts.empty(), superPerson)
      commit()
    then:
      saved.production == production
      dbEnv(envId).description == "sirilak"
      dbEnv(envId).productionEnvironment == production
      dbEnv(envId).labels*.id == (labelled ? [live.id] : [])
    when: "by the other update"
      environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(dbEnv(envId).version)
        .description("kornaphat"), Opts.empty(), superPerson)
      commit()
    then:
      dbEnv(envId).description == "kornaphat"
      dbEnv(envId).productionEnvironment == production
    where:
      description                                       | labelled | production
      "marked by an older server, not yet labelled"     | false    | true
      "unmarked by an older server, still labelled"     | true     | false
      "labelled and marked"                             | true     | true
      "neither"                                         | false    | false
  }

  def "changing or removing a label that is there for information only leaves its environments production ones, or not"() {
    given: "one marked production by an older server, one unmarked by one, each with a label for information only"
      def live = label("live", null, null, true)
      def info = label("eu", null, null)
      def marked = environment("isaan", [info])
      markProduction(marked, true)
      def unmarked = environment("khon kaen", [live, info])
      markProduction(unmarked, false)
    when:
      def renamed = update(info, new UpdateEnvironmentLabel().name("asia").version(info.version))
    then:
      dbEnv(marked).productionEnvironment
      !dbEnv(unmarked).productionEnvironment
    when:
      delete(info.id, renamed.version)
    then:
      dbEnv(marked).productionEnvironment
      dbEnv(marked).labels.isEmpty()
      !dbEnv(unmarked).productionEnvironment
      dbEnv(unmarked).labels*.id == [live.id]
  }

  def "an edit sent with an older version than the environment has is refused as a conflict, and changes nothing: #description"() {
    given: "an environment read at one version, then given the production label by someone else"
      def l1 = label("ling " + ranName(), null, null)
      def l3 = label("orm " + ranName(), null, null)
      def envId = environment("kohn kaen", [l1])
      def read = dbEnv(envId).version
      environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(read).production(true),
        Opts.empty(), superPerson)
      commit()
      def productionLabel = dbPortfolio(portfolio.id).productionLabel.id
    when: "the edit made from what was read is sent"
      environmentSqlApi.update(app.id, update.id(envId).version(read), Opts.empty(), orm)
    then:
      thrown(OptimisticLockingException)
    when:
      commit()
    then: "it still has the production label, and its description"
      dbEnv(envId).labels*.id.sort() == [l1.id, productionLabel].sort()
      dbEnv(envId).productionEnvironment
      dbEnv(envId).description == "kohn kaen"
    where:
      description          | update
      "labels"             | new UpdateEnvironmentV2().labels([])
      "a description"      | new UpdateEnvironmentV2().description("chago")
  }

  def "an environment told it is not a production one while a label it keeps is made shown as production is not one"() {
    given: "a production environment, which also has a label there for information only"
      def eu = label("eu", null, null)
      def envId = environment("kohn kaen", [eu])
      environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(dbEnv(envId).version).production(true),
        Opts.empty(), superPerson)
      commit()
      def read = dbEnv(envId).version
    when: "this transaction makes that label shown as production, and the other says the environment is not a production one"
      labelApi.update(portfolio.id, eu.id, new UpdateEnvironmentLabel().name("eu").shownAsProduction(true)
        .version(eu.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(read).production(false),
          Opts.empty(), orm)
      }
    then: "every label shown as production is taken off it, as it now is"
      failed == null
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).labels.empty
  }

  def "an environment told it is not a production one while one of its production labels is made information only keeps that label"() {
    given: "a production environment with two labels shown as production"
      def emea = label("emea " + ranName(), null, null, true)
      def live = label("live " + ranName(), null, null, true)
      def envId = environment("kohn kaen", [emea, live])
      def read = dbEnv(envId).version
    when: "this transaction makes one of them there for information only, which leaves the environment a production one, and the other says it is not one"
      labelApi.update(portfolio.id, emea.id, new UpdateEnvironmentLabel().name(emea.name).shownAsProduction(false)
        .version(emea.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(read).production(false),
          Opts.empty(), orm)
      }
    then: "only the label still shown as production is taken off"
      failed == null
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.id == [emea.id]
  }

  def "an environment changed while one of its labels is removed answers without that label: #description"() {
    given: "a production environment with two labels shown as production"
      def emea = label("emea " + ranName(), null, null, true)
      def live = label("live " + ranName(), null, null, true)
      def envId = environment("kohn kaen", [emea, live])
      def read = dbEnv(envId).version
    when: "this transaction removes one, which leaves the environment a production one, and the other changes the environment"
      labelApi.delete(portfolio.id, live.id, live.version, superPerson)
      def saved = null
      def failed = whileThisCommits {
        saved = environmentSqlApi.update(app.id, change.call(new UpdateEnvironmentV2().id(envId).version(read)),
          Opts.empty(), orm)
      }
    then: "what it answers is what is stored"
      failed == null
      saved.production == production
      saved.labels*.id == (production ? [emea.id] : [])
      dbEnv(envId).productionEnvironment == production
      dbEnv(envId).labels*.id == (production ? [emea.id] : [])
    where:
      description                | change                                                || production
      "not a production one"     | { UpdateEnvironmentV2 u -> u.production(false) }      || false
      "a production one"         | { UpdateEnvironmentV2 u -> u.production(true) }       || true
      "nothing about its labels" | { UpdateEnvironmentV2 u -> u.description("tofu") }    || true
  }

  def "a new environment's values don't start as a label it loses while they wait for that label, says"() {
    given: "a string, which starts unlocked unless a label says otherwise, and a label that locks new values"
      def key = key("JUAD")
      def feature = createFeature(key, FeatureValueType.STRING)
      def locks = label("isaan " + ranName(), true, null)
    and: "a new environment with that label, saved with no values yet, as it is when its values are about to be made"
      def none = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi),
        Mock(WebhookEncryptionService))
      def envId = none.create(new CreateEnvironment().name("khon kaen " + ranName()).description("tofu")
        .labels([locks.id]), app.id, superPerson).id
      commit()
      // its own copy, as the request making it has
      def saved = db.find(DbEnvironment).setPersistenceContextScope(io.ebean.PersistenceContextScope.QUERY)
        .where().idEq(envId).findOne()
      assert saved.labels*.id == [locks.id]
    when: "this transaction takes the label off it, holding the label's lock as a change to its labels does, and the other makes its values"
      db.find(DbEnvironmentLabel).where().idEq(locks.id).forUpdate().findOne()
      db.sqlUpdate("delete from fh_env_label_link where fk_environment_id = :env and fk_label_id = :label")
        .setParameter("env", envId).setParameter("label", locks.id).execute()
      def failed = whileThisCommits {
        def tx = db.beginTransaction()
        try {
          EnvironmentLabels.INSTANCE.lockForNewValues(saved)
          internalFeatureApi.createMissingFeatureValues(
            [db.find(io.featurehub.db.model.DbApplicationFeature, feature.id)], saved, dbSuperPerson)
          tx.commit()
        } finally {
          tx.end()
        }
      }
    then: "they start as the environment's labels now say: unlocked"
      failed == null
      saved.labels.empty
      !value(envId, key).locked
      dbEnv(envId).labels.empty
  }

  def "a new environment given a label while its values are made is answered, and published, as it is stored"() {
    given: "a label shown as production"
      def live = label("live " + ranName(), null, null, true)
      commit()
    and: "someone gives it to the new environment after it is saved, and before the request making it is done"
      def cache = Mock(CacheSource)
      def values = Mock(InternalFeatureApi)
      def creating = new EnvironmentSqlApi(db, convertUtils, cache, archiveStrategy, values,
        Mock(WebhookEncryptionService))
      def published = null
    when:
      def created = creating.create(new CreateEnvironment().name("khon kaen " + ranName()).description("tofu"), app.id,
        superPerson)
    then:
      1 * values.createMissingFeatureValues(_, _, _) >> { features, DbEnvironment env, who ->
        environmentSqlApi.updateEnvironment(env.id, new UpdateEnvironment().version(env.version).labels([live.id]),
          Opts.empty(), superPerson)
        return []
      }
      1 * cache.updateEnvironment(_, _) >> { DbEnvironment env, action -> published = env }
    and: "its production flag and version go with its labels"
      created.labels*.id == [live.id]
      created.production
      created.version == dbEnv(created.id).version
      published.productionEnvironment
      published.version == created.version
  }

  def "an environment told it is a production one while the label that made it one is made information only is refused as a conflict"() {
    given: "an environment an older server left not a production one, with a label shown as production"
      def live = label("live " + ranName(), null, null, true)
      def envId = environment("kohn kaen", [live])
      markProduction(envId, false)
      def read = dbEnv(envId).version
    when: "this transaction makes that label there for information only, which changes nothing of the environment, and the other says it is a production one"
      labelApi.update(portfolio.id, live.id, new UpdateEnvironmentLabel().name(live.name).shownAsProduction(false)
        .version(live.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.update(app.id, new UpdateEnvironmentV2().id(envId).version(read).production(true)
          .description("abu chicken"), Opts.empty(), orm)
      }
    then: "it isn't saved as not a production one: the client reads it again"
      failed instanceof OptimisticLockingException
      !dbEnv(envId).productionEnvironment
      dbEnv(envId).description == "kohn kaen"
      dbEnv(envId).labels*.id == [live.id]
  }

  def "a new environment's values start as a label it is given once it is saved, and before they are made, says"() {
    given: "a string, which starts unlocked unless a label says otherwise, and a label that locks new values"
      def key = key("FWEND")
      def feature = createFeature(key, FeatureValueType.STRING)
      def locks = label("isaan " + ranName(), true, null)
    and: "a new environment, saved with no labels and no values yet, as it is when its values are about to be made"
      def none = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi),
        Mock(WebhookEncryptionService))
      def envId = none.create(new CreateEnvironment().name("khon kaen " + ranName()).description("tofu"), app.id,
        superPerson).id
      commit()
      // its own copy, as the request making it has, not the one this transaction's later reads change
      def saved = db.find(DbEnvironment).setPersistenceContextScope(io.ebean.PersistenceContextScope.QUERY)
        .where().idEq(envId).findOne()
      assert saved.labels.empty
    and: "someone gives it the label"
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(saved.version).labels([locks.id]),
        Opts.empty(), superPerson)
      commit()
    when: "its values are made"
      EnvironmentLabels.INSTANCE.lockForNewValues(saved)
      internalFeatureApi.createMissingFeatureValues([db.find(io.featurehub.db.model.DbApplicationFeature, feature.id)],
        saved, dbSuperPerson)
      commit()
    then: "they start as the label says"
      saved.labels*.id == [locks.id]
      value(envId, key).locked
      dbEnv(envId).labels*.id == [locks.id]
  }

  def "a new environment's values start as its label says, if the label is changed once it is saved and before they are made"() {
    given: "a string, which starts unlocked unless a label says otherwise"
      def key = key("CHAR_SIU")
      createFeature(key, FeatureValueType.STRING)
      def eu = label("eu " + ranName(), null, null)
      Thread changing = null
      boolean waited = false
    and: "the values are made once someone has started to make the label lock new values"
      def making = new EnvironmentSqlApi(db, convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi) {
        createMissingFeatureValues(_ as Collection, _ as DbEnvironment, _ as DbPerson) >> { Collection features, DbEnvironment env, DbPerson who ->
          changing = Thread.start {
            labelApi.update(portfolio.id, eu.id, new UpdateEnvironmentLabel().name(eu.name).lockDefault(true)
              .version(eu.version), superPerson)
          }
          waited = waitsForALock(changing)
          return internalFeatureApi.createMissingFeatureValues(features, env, who)
        }
      }, Mock(WebhookEncryptionService))
    when:
      def envId = making.create(new CreateEnvironment().name("khon kaen " + ranName()).description("sirilak").labels([eu.id]),
        app.id, superPerson).id
      changing.join(10000)
      commit()
    then: "the change waited for the values to be made, so they start as the label said when they were"
      waited
      !value(envId, key).locked
  }

  def "an environment edited while its label is being made shown as production is refused as a conflict, and is a production one"() {
    given:
      def live = label("live", null, null)
      def envId = environment("kohn kaen", [live])
      def read = dbEnv(envId).version
      commit()
    when:
      labelApi.update(portfolio.id, live.id, new UpdateEnvironmentLabel().name("live").shownAsProduction(true)
        .version(live.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(read).description("chago"),
          Opts.empty(), orm)
      }
    then:
      failed instanceof OptimisticLockingException
      dbEnv(envId).productionEnvironment
      dbEnv(envId).description == "kohn kaen"
  }

  def "a label made not shown as production while another is removed leaves no environment a production one"() {
    given: "an environment with two labels shown as production"
      def live = label("live", null, null, true)
      def eu = label("eu", null, null, true)
      def envId = environment("kohn kaen", [live, eu])
      commit()
    when:
      labelApi.update(portfolio.id, live.id, new UpdateEnvironmentLabel().name("live").shownAsProduction(false)
        .version(live.version), superPerson)
      def failed = whileThisCommits { labelApi.delete(portfolio.id, eu.id, eu.version, orm) }
    then:
      failed == null
      dbEnv(envId).labels*.id == [live.id]
      !dbEnv(envId).productionEnvironment
  }

  def "a label removed while it is being #how is refused as not one of the portfolio's"() {
    given:
      def eu = label("eu", null, null)
      def envId = environment("kohn kaen", [])
      def read = dbEnv(envId).version
      commit()
    when:
      labelApi.delete(portfolio.id, eu.id, eu.version, superPerson)
      def failed = whileThisCommits {
        if (how == "given to an environment") {
          environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(read).labels([eu.id]),
            Opts.empty(), orm)
        } else {
          environmentSqlApi.create(new CreateEnvironment().name("staging").description("staging").labels([eu.id]),
            app.id, superPerson)
        }
      }
    then:
      failed instanceof EnvironmentLabelApi.LabelNotInPortfolioException
      dbEnv(envId).labels.isEmpty()
    where:
      how << ["given to an environment", "given to a new environment"]
  }

  def "an environment being taken off a label that is made shown as production first is refused as a conflict"() {
    given:
      def live = label("live", null, null)
      def envId = environment("kohn kaen", [live])
      def read = dbEnv(envId).version
      commit()
    when:
      labelApi.update(portfolio.id, live.id, new UpdateEnvironmentLabel().name("live").shownAsProduction(true)
        .version(live.version), superPerson)
      def failed = whileThisCommits {
        environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().version(read).labels([]), Opts.empty(), orm)
      }
    then: "the environment has changed since it was read"
      failed instanceof OptimisticLockingException
      dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.id == [live.id]
  }

  def "the history of a portfolio that doesn't exist is null, and of a label it never had is empty"() {
    expect:
      labelApi.history(UUID.randomUUID(), UUID.randomUUID(), null, null) == null
      labelApi.history(portfolio.id, UUID.randomUUID(), null, null).items.isEmpty()
  }

  def "a page of history too far on to count to is empty, not the first page again"() {
    given:
      def chago = label("chago", null, null)
    when:
      def history = labelApi.history(portfolio.id, chago.id, 20, 1073741824)
    then:
      history.items.isEmpty()
      history.pagination.total == 1
      history.pagination.page == 1073741824
      labelApi.history(portfolio.id, chago.id, 20, 0).items.size() == 1
  }

  def "the portfolio's production label can't be removed, so production environments stay ones"() {
    given:
      def envId = environmentSqlApi.create(new CreateEnvironment().name("production").description("ling")
        .production(true), app.id, superPerson).id
      commit()
      def builtIn = dbPortfolio(portfolio.id).productionLabel
    when:
      labelApi.delete(portfolio.id, builtIn.id, builtIn.version, superPerson)
    then: "it is refused, and the label and its environment are as they were"
      thrown(EnvironmentLabelApi.ProductionLabelCantBeRemovedException)
      commit()
      dbPortfolio(portfolio.id).productionLabel.id == builtIn.id
      dbEnv(envId).productionEnvironment
      dbEnv(envId).labels*.id == [builtIn.id]
  }

  def "the portfolio's production label can't stop being shown as production, so production environments stay ones"() {
    given:
      def first = environmentSqlApi.create(new CreateEnvironment().name("production").description("ling")
        .production(true), app.id, superPerson).id
      commit()
      def builtIn = labelApi.get(portfolio.id, dbPortfolio(portfolio.id).productionLabel.id, false)
    when: "it is changed with shown as production turned off, or left out"
      update(builtIn, new UpdateEnvironmentLabel().name("production").lockDefault(true).shownAsProduction(shown)
        .version(builtIn.version))
    then: "it is refused, and the label is as it was"
      thrown(EnvironmentLabelApi.ProductionLabelMustBeShownAsProductionException)
      labelApi.get(portfolio.id, builtIn.id, false).shownAsProduction
      dbEnv(first).productionEnvironment
    when: "an environment is then created as a production one"
      def next = environmentSqlApi.create(new CreateEnvironment().name("live").description("orm")
        .production(true), app.id, superPerson)
      commit()
    then:
      next.production
      dbEnv(next.id).productionEnvironment
    and: "its other settings can still be changed"
      update(builtIn, new UpdateEnvironmentLabel().name("live production").lockDefault(false).shownAsProduction(true)
        .version(builtIn.version)).lockDefault == false
    where:
      shown << [false, null]
  }

  def "a portfolio with a label named production that isn't its production label makes that one its production label"() {
    given:
      def own = label("Production", false, null)
      def already = environment("uni", [own])
    when:
      def env = environmentSqlApi.create(new CreateEnvironment().name("production").description("ling")
        .production(true), app.id, superPerson)
      // the spec's transaction read the label as it gave it to the environment: read it as it is now
      db.currentTransaction().commit()
      commit()
    then: "it is now shown as production, and its own defaults stay"
      env.labels*.id == [own.id]
      with(labelApi.get(portfolio.id, own.id, false)) {
        shownAsProduction && builtInProduction && lockDefault == false
      }
    and: "the environment that already had it is now a production one too"
      dbEnv(already).productionEnvironment
      environmentSqlApi.get(already, Opts.empty(), superPerson).production
  }

  def "an environment whose edit makes its label the production one is a production one, even if the edit is then refused"() {
    given:
      def own = label("Production", false, null)
      def envId = environment("isaan", [own])
      def version = dbEnv(envId).version
      def edited = dbEnv(envId)
    when: "the edit sets production, which makes the label the portfolio's production one, but isn't saved"
      EnvironmentLabels.INSTANCE.setProduction(edited, dbPortfolio(portfolio.id), true, dbSuperPerson)
      db.currentTransaction().rollback()
      commit()
    then: "it agrees with its label, and another edit of it can still be saved"
      labelApi.get(portfolio.id, own.id, false).shownAsProduction
      dbEnv(envId).productionEnvironment
      dbEnv(envId).version == version
  }

  def "a new environment's values start as its label says once it is saved, if the label is changed as it is made"() {
    given: "a string, which starts unlocked unless a label says otherwise"
      def key = key("TOFU")
      createFeature(key, FeatureValueType.STRING)
      def eu = label("eu", null, null)
    when: "the label is made one that locks new values, while an environment with it is being made"
      labelApi.update(portfolio.id, eu.id, new UpdateEnvironmentLabel().name("eu").lockDefault(true).version(eu.version), superPerson)
      UUID envId = null
      def failed = whileThisCommits {
        envId = environmentSqlApi.create(new CreateEnvironment().name("khon kaen").description("sirilak").labels([eu.id]),
          app.id, superPerson).id
      }
    then:
      failed == null
      value(envId, key).locked
  }

  def "a new #type feature starts as the environment's labels say: #description"() {
    given:
      def labels = settings.collect { lock, retire -> label("label " + ranName(), lock, retire) }
      def envId = environment("ling " + ranName(), labels)
      def key = key("FIONA")
    when:
      createFeature(key, type)
    then:
      value(envId, key).locked == locked
      value(envId, key).retired == retired
    where:
      type                     | settings                     | locked | retired | description
      FeatureValueType.STRING  | []                           | false  | false   | "no labels, as the type starts"
      FeatureValueType.BOOLEAN | []                           | true   | false   | "no labels, as the type starts"
      FeatureValueType.STRING  | [[null, null]]               | false  | false   | "information only labels, as the type starts"
      FeatureValueType.BOOLEAN | [[null, null]]               | true   | false   | "information only labels, as the type starts"
      FeatureValueType.STRING  | [[true, null]]               | true   | false   | "locked"
      FeatureValueType.BOOLEAN | [[false, null]]              | false  | false   | "unlocked"
      FeatureValueType.JSON    | [[null, true]]               | false  | true    | "retired"
      FeatureValueType.NUMBER  | [[false, false], [true, null]] | true | false   | "locked beats unlocked"
      FeatureValueType.NUMBER  | [[true, false], [null, true]]  | true | true    | "retired beats not retired"
      FeatureValueType.BOOLEAN | [[false, null], [null, null]]  | false | false  | "an information only label doesn't count"
  }

  def "someone who can create a feature gets the labels' defaults where they have no permission to lock or retire"() {
    given: "orm has no roles in the environment"
      def envId = environment("production " + ranName(), [label("locked and retired", true, true)])
      def key = key("ORMKORN")
    when:
      createFeature(key, FeatureValueType.STRING, orm)
    then:
      with(value(envId, key)) { locked && retired && whoUpdated.id == orm.id.id }
  }

  def "a first value sent with no version replaces one that is still as its environment's labels made it"() {
    given: "a string starts locked and retired where the label says so"
      def envId = environment("kohn kaen " + ranName(), [label("locked and retired " + ranName(), true, true)])
      def key = key("FWEND")
      createFeature(key, FeatureValueType.STRING)
      commit()
      def features = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi),
        new UpdateFeatureApiImpl(convertUtils, Mock(CacheSource), featureMessagingPublisher))
      def everything = new PersonFeaturePermission.Builder().person(superPerson)
        .roles(RoleType.values().toList().toSet()).appRoles(ApplicationRoleType.values().toList().toSet()).build()
    when: "a client sends a first value with no version, as it would to make the value"
      features.createFeatureValueForEnvironment(envId, key,
        new FeatureValue().key(key).locked(false).retired(false).valueString("abu chicken"), everything)
    then: "it is taken as a change to the value the feature started with"
      with(value(envId, key)) { defaultValue == "abu chicken" && !locked && !retired }
  }

  def "once a label says something else of new values, a first value sent with no version is a conflict, and with its version is taken"() {
    given: "a string that started locked, as its environment's label said"
      def label = label("isaan", true, null)
      def envId = environment("khon kaen " + ranName(), [label])
      def key = key("LINGORM")
      createFeature(key, FeatureValueType.STRING)
      commit()
      def features = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi),
        new UpdateFeatureApiImpl(convertUtils, Mock(CacheSource), featureMessagingPublisher))
      def everything = new PersonFeaturePermission.Builder().person(superPerson)
        .roles(RoleType.values().toList().toSet()).appRoles(ApplicationRoleType.values().toList().toSet()).build()
    and: "the label then says new values start unlocked, which leaves it locked: it could now be a lock someone set"
      update(label, new UpdateEnvironmentLabel().name("isaan").lockDefault(false).version(label.version))
    when:
      features.createFeatureValueForEnvironment(envId, key,
        new FeatureValue().key(key).locked(false).valueString("abu chicken"), everything)
    then:
      thrown(OptimisticLockingException)
    when: "the client reads the value, and sends its version"
      commit()
      def read = features.getFeatureValueForEnvironment(envId, key, Opts.empty())
      features.createFeatureValueForEnvironment(envId, key,
        new FeatureValue().key(key).version(read.version).id(read.id).locked(false).valueString("abu chicken"), everything)
    then:
      read.locked
      with(value(envId, key)) { defaultValue == "abu chicken" && !locked }
  }

  def "once a label says something else of new values, a first value sent with no version is #outcome when the value was made #made"() {
    given: "a string made as its environment's label said"
      def label = label("isaan " + ranName(), lockBefore, retireBefore)
      def envId = environment("khon kaen " + ranName(), [label])
      def key = key("JUAD")
      createFeature(key, FeatureValueType.STRING)
      commit()
      def features = new FeatureSqlApi(convertUtils, new RolloutStrategyValidationUtils(), Mock(CacheSourceFeatureGroupApi),
        new UpdateFeatureApiImpl(convertUtils, Mock(CacheSource), featureMessagingPublisher))
      def everything = new PersonFeaturePermission.Builder().person(superPerson)
        .roles(RoleType.values().toList().toSet()).appRoles(ApplicationRoleType.values().toList().toSet()).build()
    and: "the label then says something else of new values"
      update(label, new UpdateEnvironmentLabel().name(label.name).lockDefault(lockAfter).retireDefault(retireAfter)
        .version(label.version))
    when:
      Throwable failed = null
      try {
        features.createFeatureValueForEnvironment(envId, key,
          new FeatureValue().key(key).locked(false).retired(false).valueString("abu chicken"), everything)
      } catch (OptimisticLockingException e) {
        failed = e
      }
      commit()
    then: "one unlocked and not retired holds nothing someone could have set, so it is taken; one the label locked or retired is not"
      (failed != null) == conflict
      value(envId, key).defaultValue == (conflict ? null : "abu chicken")
    where:
      made                          | lockBefore | retireBefore | lockAfter | retireAfter || conflict
      "unlocked, then locks"        | false      | null         | true      | null        || false
      "not retired, then retires"   | null       | false        | null      | true        || false
      "retired, then doesn't"       | null       | true         | null      | false       || true
      "locked, then unlocks"        | true       | null         | false     | null        || true
      outcome = conflict ? "a conflict" : "taken"
  }

  def "a new environment's values for the features already there start as its labels say"() {
    given:
      def key = key("KORNAPHAT")
      createFeature(key, FeatureValueType.STRING)
    when:
      def envId = environment("sethratanapong", [label("locked", true, null)])
    then:
      value(envId, key).locked
  }

  def "changing a label, or an environment's labels, changes no value that exists"() {
    given:
      def lockLabel = label("lock " + ranName(), null, null)
      def envId = environment("always wonder", [lockLabel])
      def key = key("JUAD")
      createFeature(key, FeatureValueType.STRING)
      def before = value(envId, key)
    when:
      update(lockLabel, new UpdateEnvironmentLabel().name(lockLabel.name).lockDefault(true)
        .retireDefault(true).version(lockLabel.version), superPerson)
      environmentSqlApi.updateEnvironment(envId, new UpdateEnvironment().production(true)
        .version(dbEnv(envId).version), Opts.empty(), superPerson)
      def after = value(envId, key)
    then:
      !after.locked && !after.retired
      after.version == before.version
  }

  def "the backfill gives each portfolio with applications its production label, on the environments that were production ones"() {
    given: "environments marked production before there were labels"
      def prod = environment("production", [])
      def dev = environment("dev", [])
      def prodEnv = dbEnv(prod)
      prodEnv.productionEnvironment = true
      db.save(prodEnv)
      def empty = newPortfolio("Fwend")
      def key = key("UNI")
      createFeature(key, FeatureValueType.STRING)
      def before = value(prod, key)
      def irina = new DbPerson.Builder().email(ranName() + "-irina@omu.example").name("Irina").build()
      db.save(irina)
      db.currentTransaction().commitAndContinue()
      def backfill = new EnvironmentLabelBackfill(convertUtils, Mock(InternalPersonApi) { findSuperUserToBlame(_) >> irina })
    when:
      backfill.backfill()
      def builtIn = dbPortfolio(portfolio.id).productionLabel
    then:
      builtIn.name == "production" && builtIn.legacyProduction && builtIn.lockDefault && builtIn.retireDefault == false
      builtIn.whoCreated.id == irina.id
      dbEnv(prod).labels*.id == [builtIn.id]
      dbEnv(prod).productionEnvironment
      dbEnv(dev).labels.isEmpty()
      !dbEnv(dev).productionEnvironment
      dbPortfolio(empty.id).productionLabel == null
      environmentSqlApi.get(prod, Opts.empty(), superPerson).production
    and: "no value changed"
      value(prod, key).version == before.version
      !value(prod, key).locked
    when: "it runs again"
      backfill.backfill()
    then: "nothing more is made"
      db.find(DbEnvironmentLabel).where().eq("portfolio.id", portfolio.id).findCount() == 1
  }

  // an environment marked production with no label, as the data was before labels, or as an older server leaves it
  UUID productionWithNoLabel(String name, DbApplication a = app) {
    def id = environment(name, [], a)
    def env = dbEnv(id)
    env.productionEnvironment = true
    db.save(env)
    commit()
    return id
  }

  EnvironmentLabelBackfill backfillBy(DbPerson person) {
    return new EnvironmentLabelBackfill(convertUtils, Mock(InternalPersonApi) { findSuperUserToBlame(_) >> person })
  }

  def "the backfill labels a portfolio's production environments even when one was given the label through the API first"() {
    given: "one environment marked production before there were labels, and one set as production through the API"
      def old = productionWithNoLabel("production")
      def viaApi = environmentSqlApi.create(new CreateEnvironment().name("live").description("kwong")
        .production(true), app.id, superPerson).id
      commit()
      def builtIn = dbPortfolio(portfolio.id).productionLabel
    when:
      backfillBy(dbSuperPerson).backfill()
    then: "both have the portfolio's production label, and no other label is made"
      dbEnv(old).labels*.id == [builtIn.id]
      dbEnv(viaApi).labels*.id == [builtIn.id]
      environmentSqlApi.get(old, Opts.empty(), superPerson).production
      db.find(DbEnvironmentLabel).where().eq("portfolio.id", portfolio.id).findCount() == 1
  }

  def "an edit of an environment read before the backfill labelled it is refused as a conflict"() {
    given:
      def prod = productionWithNoLabel("production")
      def read = dbEnv(prod).version
    when:
      backfillBy(dbSuperPerson).backfill()
      commit()
      environmentSqlApi.updateEnvironment(prod, new UpdateEnvironment().version(read).production(false), Opts.empty(), orm)
    then:
      thrown(OptimisticLockingException)
      dbEnv(prod).productionEnvironment
      dbEnv(prod).labels*.id == [dbPortfolio(portfolio.id).productionLabel.id]
  }

  def "a portfolio the backfill can't do is left for a later start, and the others are still done"() {
    given:
      def failing = productionWithNoLabel("production")
      def other = newPortfolio("Kornaphat")
      def otherProd = productionWithNoLabel("live", newApp(other, "keep silent"))
      def backfill = new EnvironmentLabelBackfill(convertUtils,
        Mock(InternalPersonApi) { findSuperUserToBlame(_) >> dbSuperPerson }) {
        @Override
        boolean backfillPortfolio(UUID portfolioId, Map<UUID, DbPerson> blame) {
          if (portfolioId == portfolio.id) throw new IllegalStateException("isaan is unreachable")
          return super.backfillPortfolio(portfolioId, blame)
        }
      }
    when:
      backfill.backfill()
    then: "it doesn't fail the job, so the jobs after it still run"
      notThrown(Exception)
    and: "the other portfolio is done, and the one that failed is left as it was"
      dbEnv(otherProd).labels*.id == [dbPortfolio(other.id).productionLabel.id]
      dbEnv(failing).labels.isEmpty()
  }

  def "once the job is done, later starts label a production environment with no label, and leave one that is no longer one"() {
    given: "the job is done"
      def job = new DbAfterMigrationJob()
      job.id = 8
      job.jobName = "environment-production-labels"
      job.completed = true
      db.save(job)
    and: "a portfolio whose environment was made a production one and then not one, and one with an environment left marked production with no label"
      def notProd = environmentSqlApi.create(new CreateEnvironment().name("production").description("ling")
        .production(true), app.id, superPerson).id
      commit()
      environmentSqlApi.updateEnvironment(notProd, new UpdateEnvironment().production(false)
        .version(dbEnv(notProd).version), Opts.empty(), superPerson)
      commit()
      def other = newPortfolio("Sirilak")
      def unlabelled = productionWithNoLabel("live", newApp(other, "keep silent"))
      def server = Stub(ServiceLocator) {
        getService(Database) >> db
        getService(EnvironmentLabelBackfill) >> backfillBy(dbSuperPerson)
      }
    when: "the server starts again"
      new ComplexUpdateMigrations().startUp(server)
    then:
      dbEnv(unlabelled).labels*.id == [dbPortfolio(other.id).productionLabel.id]
      !dbEnv(notProd).productionEnvironment
      dbEnv(notProd).labels.isEmpty()
    cleanup:
      db.find(DbAfterMigrationJob).where().idEq(8).delete()
  }
}
