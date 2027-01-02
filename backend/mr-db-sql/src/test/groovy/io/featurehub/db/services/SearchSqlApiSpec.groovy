package io.featurehub.db.services

import io.ebean.test.LoggedSql
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbApplicationRolloutStrategy
import io.featurehub.db.model.DbFeatureGroup
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolioRolloutStrategy
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbServiceAccount
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.Application
import io.featurehub.mr.model.ApplicationGroupRole
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.ApplicationRolloutStrategy
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.PortfolioRolloutStrategy
import io.featurehub.mr.model.ScheduledRolloutStatus
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.UpdateGroup
import org.apache.commons.lang3.RandomStringUtils
import spock.lang.Shared

/**
 * The search box must never show what the person couldn't already open: each person here holds a different kind of
 * access, and sees only the features and applications that access allows.
 */
class SearchSqlApiSpec extends BaseSpec {
  @Shared SearchSqlApi searchApi
  @Shared ApplicationSqlApi appApi
  @Shared EnvironmentSqlApi environmentSqlApi
  @Shared PortfolioSqlApi portfolioApi
  // every name carries it, so other specs' data in the same database never matches
  @Shared String tag
  @Shared Portfolio bakery
  @Shared Portfolio studio
  @Shared Application charSiu
  @Shared Application tofu
  @Shared Application isaan
  @Shared Person ling     // administers the bakery portfolio
  @Shared Person orm      // reads one environment of charSiu
  @Shared Person fiona    // creates features in tofu, with no environment role
  @Shared Person uni      // a member of a bakery group that has a role in no environment
  @Shared Person kornaphat // holds an environment permission with no roles in charSiu
  @Shared Person juad     // in no group at all
  @Shared UUID bakeryAdminGroup

  def setupSpec() {
    baseSetupSpec()
    tag = RandomStringUtils.secure().nextAlphabetic(8).toLowerCase()

    def personSqlApi = new PersonSqlApi(database, convertUtils, archiveStrategy, Mock(InternalGroupSqlApi))
    environmentSqlApi = new EnvironmentSqlApi(database, convertUtils, cacheSource, archiveStrategy,
      new InternalFeatureSqlApi(convertUtils, cacheSource, featureMessagingPublisher), Mock(WebhookEncryptionService))
    appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, internalFeatureApi)
    portfolioApi = new PortfolioSqlApi(database, convertUtils, Mock(ArchiveStrategy))
    searchApi = new SearchSqlApi(convertUtils)

    ling = personSqlApi.createPerson("ling-${tag}@kwongpastry.com", "Lingling Kwong", "password123", superuser, Opts.empty())
    orm = personSqlApi.createPerson("orm-${tag}@kwongpastry.com", "Orm Kornaphat", "password123", superuser, Opts.empty())
    fiona = personSqlApi.createPerson("fiona-${tag}@kwongpastry.com", "Fiona", "password123", superuser, Opts.empty())
    uni = personSqlApi.createPerson("uni-${tag}@kwongpastry.com", "Uni", "password123", superuser, Opts.empty())
    kornaphat = personSqlApi.createPerson("kornaphat-${tag}@kwongpastry.com", "Kornaphat Sethratanapong", "password123", superuser, Opts.empty())
    juad = personSqlApi.createPerson("juad-${tag}@kwongpastry.com", "Juad", "password123", superuser, Opts.empty())

    bakery = portfolioApi.createPortfolio(new CreatePortfolio().name("Kwong Pastry ${tag}"), Opts.empty(), superuser)
    studio = portfolioApi.createPortfolio(new CreatePortfolio().name("Always Wonder ${tag}"), Opts.empty(), superuser)

    // ling administers the bakery before its environments exist, as the admin group is given roles in each new one
    def bakeryAdmins = groupSqlApi.createGroup(bakery.id, new CreateGroup().name("bakery admins ${tag}").admin(true), superPerson)
    groupSqlApi.addPersonsToGroup(bakeryAdmins.id, [ling.id.id], superuser, Opts.empty())
    bakeryAdminGroup = bakeryAdmins.id

    charSiu = appApi.createApplication(bakery.id, new CreateApplication().name("Char Siu ${tag}").description("buns"), superPerson)
    tofu = appApi.createApplication(bakery.id, new CreateApplication().name("Tofu ${tag}").description("tarts"), superPerson)
    isaan = appApi.createApplication(studio.id, new CreateApplication().name("Isaan ${tag}").description("khon kaen"), superPerson)

    def charSiuDev = environmentSqlApi.create(new CreateEnvironment().name("dev").description("dev"), charSiu.id, superPerson)
    def charSiuProd = environmentSqlApi.create(new CreateEnvironment().name("prod").description("prod"), charSiu.id, superPerson)
    def tofuDev = environmentSqlApi.create(new CreateEnvironment().name("dev").description("dev"), tofu.id, superPerson)
    def isaanDev = environmentSqlApi.create(new CreateEnvironment().name("dev").description("dev"), isaan.id, superPerson)

    // one of each of the other kinds the search finds, named after where it is, and one archived of each
    serviceAccount(bakery.id, "bakery")
    serviceAccount(studio.id, "studio")
    serviceAccount(bakery.id, "retired").with { it.whenArchived = java.time.LocalDateTime.now(); database.save(it) }
    portfolioStrategy(bakery.id, "bakery")
    portfolioStrategy(studio.id, "studio")
    portfolioStrategy(bakery.id, "retired").with { it.whenArchived = java.time.LocalDateTime.now(); database.save(it) }
    applicationStrategy(charSiu.id, "char siu")
    applicationStrategy(tofu.id, "tofu")
    applicationStrategy(isaan.id, "isaan")
    applicationStrategy(charSiu.id, "retired").with { it.whenArchived = java.time.LocalDateTime.now(); database.save(it) }
    featureGroup(charSiuDev.id, "char siu dev")
    featureGroup(charSiuProd.id, "char siu prod")
    featureGroup(tofuDev.id, "tofu dev")
    featureGroup(isaanDev.id, "isaan dev")
    featureGroup(charSiuDev.id, "retired").with { it.whenArchived = java.time.Instant.now(); database.save(it) }
    rollout(charSiuDev.id, "char siu dev")
    rollout(charSiuProd.id, "char siu prod")
    rollout(isaanDev.id, "isaan dev")
    rollout(charSiuDev.id, "retired").with { it.archivedAt = java.time.Instant.now(); database.save(it) }

    feature(charSiu, "${tag}_keep_silent", "Keep silent")
    feature(charSiu, "${tag}_omu", "Omu and Co banner")
    feature(tofu, "${tag}_tofu_tart", "Tofu tart special")
    feature(isaan, "${tag}_som_tum", "Som tum")
    feature(charSiu, "${tag}_retired", "Retired banner")
    appApi.deleteApplicationFeature(charSiu.id, "${tag}_retired".toString())

    def readers = groupSqlApi.createGroup(bakery.id, new CreateGroup().name("char siu readers ${tag}"), superPerson)
    readers = groupSqlApi.addPersonsToGroup(readers.id, [orm.id.id], superuser, Opts.empty())
    groupSqlApi.updateGroup(readers.id, new UpdateGroup().version(readers.version).environmentRoles([
      new EnvironmentGroupRole().environmentId(charSiuDev.id).roles([RoleType.READ])
    ]), null, false, true, superuser, Opts.empty())

    def creators = groupSqlApi.createGroup(bakery.id, new CreateGroup().name("tofu creators ${tag}"), superPerson)
    creators = groupSqlApi.addPersonsToGroup(creators.id, [fiona.id.id], superuser, Opts.empty())
    groupSqlApi.updateGroup(creators.id, new UpdateGroup().version(creators.version).applicationRoles([
      new ApplicationGroupRole().applicationId(tofu.id).groupId(creators.id).roles([ApplicationRoleType.FEATURE_CREATE])
    ]), tofu.id, true, false, superuser, Opts.empty())

    def members = groupSqlApi.createGroup(bakery.id, new CreateGroup().name("bakery members ${tag}"), superPerson)
    groupSqlApi.addPersonsToGroup(members.id, [uni.id.id], superuser, Opts.empty())

    // an environment permission with no roles in it: it lists the application but doesn't let them read features
    def listers = groupSqlApi.createGroup(bakery.id, new CreateGroup().name("char siu listers ${tag}"), superPerson)
    groupSqlApi.addPersonsToGroup(listers.id, [kornaphat.id.id], superuser, Opts.empty())
    database.sqlUpdate("insert into fh_acl (id, environment_id, group_id, roles, version, when_created, when_updated) " +
      "values (:id, :env, :group, '', 1, current_timestamp, current_timestamp)")
      .setParameter("id", UUID.randomUUID()).setParameter("env", charSiuProd.id).setParameter("group", listers.id)
      .execute()
  }

  DbPerson getDbSuper() { return convertUtils.byPerson(superuser) }

  DbServiceAccount serviceAccount(UUID portfolioId, String where) {
    def sa = new DbServiceAccount(dbSuper, dbSuper, "sa ${where} ${tag}", null, "server-${UUID.randomUUID()}",
      "client-${UUID.randomUUID()}", convertUtils.byPortfolio(portfolioId))
    database.save(sa)
    return sa
  }

  DbPortfolioRolloutStrategy portfolioStrategy(UUID portfolioId, String where) {
    def name = "ps ${where} ${tag}".toString()
    def rs = new DbPortfolioRolloutStrategy(convertUtils.byPortfolio(portfolioId), RandomStringUtils.secure().nextAlphanumeric(8),
      new PortfolioRolloutStrategy().id(UUID.randomUUID()).name(name))
    rs.name = name
    rs.whoChanged = dbSuper
    database.save(rs)
    return rs
  }

  DbApplicationRolloutStrategy applicationStrategy(UUID appId, String where) {
    def name = "as ${where} ${tag}".toString()
    def rs = new DbApplicationRolloutStrategy(convertUtils.byApplication(appId), RandomStringUtils.secure().nextAlphanumeric(8),
      new ApplicationRolloutStrategy().id(UUID.randomUUID()).name(name))
    rs.name = name
    rs.whoChanged = dbSuper
    database.save(rs)
    return rs
  }

  DbFeatureGroup featureGroup(UUID envId, String where) {
    def group = new DbFeatureGroup("fg ${where} ${tag}".toString(), convertUtils.byEnvironment(envId))
    group.whoCreated = dbSuper
    database.save(group)
    return group
  }

  DbScheduledRollout rollout(UUID envId, String where) {
    def env = convertUtils.byEnvironment(envId)
    def rollout = new DbScheduledRollout()
    rollout.environment = env
    rollout.organizationId = env.parentApplication.portfolio.organization.id
    rollout.name = "ro ${where} ${tag}".toString()
    rollout.timeZone = "UTC"
    rollout.status = ScheduledRolloutStatus.DRAFT
    rollout.owner = dbSuper
    rollout.createdBy = dbSuper
    rollout.whoUpdated = dbSuper
    database.save(rollout)
    return rollout
  }

  /** what [person] finds of each of the other kinds, by where each is ("char siu dev") */
  Map<String, Set<String>> others(Person person, UUID portfolioId = null) {
    def id = person.id.id
    def where = { String prefix, List items -> items*.name.collect { it.replace("${prefix} ", '').replace(" ${tag}", '') } as Set }
    return [
      serviceAccounts      : where('sa', searchApi.findServiceAccounts(id, tag, portfolioId, 20).items),
      portfolioStrategies  : where('ps', searchApi.findPortfolioStrategies(id, tag, portfolioId, 20).items),
      applicationStrategies: where('as', searchApi.findApplicationStrategies(id, tag, portfolioId, 20).items),
      featureGroups        : where('fg', searchApi.findFeatureGroups(id, tag, portfolioId, 20).items),
      scheduledRollouts    : where('ro', searchApi.findScheduledRollouts(id, tag, portfolioId, 20).items),
    ]
  }

  void feature(Application app, String key, String name) {
    appApi.createApplicationFeature(app.id, new CreateFeature().key(key).name(name).valueType(FeatureValueType.BOOLEAN),
      superPerson, Opts.empty())
  }

  Set<String> featureKeys(Person person, String text = tag, UUID portfolioId = null, int max = 20) {
    return searchApi.findFeatures(person.id.id, text, portfolioId, max).items*.key.collect { it.replace("${tag}_", '') } as Set
  }

  Set<String> appNames(Person person, String text = tag, UUID portfolioId = null, int max = 20) {
    return searchApi.findApplications(person.id.id, text, portfolioId, max).items*.name.collect { it.replace(" ${tag}", '') } as Set
  }

  def "a superuser finds every live feature and application, in every portfolio"() {
    expect:
      featureKeys(superPerson) == ['keep_silent', 'omu', 'tofu_tart', 'som_tum'] as Set
      appNames(superPerson) == ['Char Siu', 'Tofu', 'Isaan'] as Set
  }

  def "a portfolio admin finds everything in their portfolio and nothing outside it"() {
    expect:
      featureKeys(ling) == ['keep_silent', 'omu', 'tofu_tart'] as Set
      appNames(ling) == ['Char Siu', 'Tofu'] as Set
  }

  def "a role in one environment finds that application and its features only"() {
    expect:
      featureKeys(orm) == ['keep_silent', 'omu'] as Set
      appNames(orm) == ['Char Siu'] as Set
  }

  def "an application role, with no environment role, finds that application and its features"() {
    expect:
      featureKeys(fiona) == ['tofu_tart'] as Set
      appNames(fiona) == ['Tofu'] as Set
  }

  def "an environment permission with no roles lists the application but finds none of its features"() {
    expect:
      featureKeys(kornaphat).isEmpty()
      appNames(kornaphat) == ['Char Siu'] as Set
  }

  def "an application permission with no roles in it finds neither the application, its features nor its strategies"() {
    given: "chago can edit tofu's strategies"
      def chago = convertUtils.toPerson(new DbPerson.Builder().email("chago-${tag}@kwongpastry.com").name("Chago").build()
        .with { database.save(it); it })
      def group = groupSqlApi.createGroup(bakery.id, new CreateGroup().name("tofu strategists ${tag}"), superPerson)
      groupSqlApi.addPersonsToGroup(group.id, [chago.id.id], superuser, Opts.empty())
      def setRoles = { List<ApplicationRoleType> roles ->
        groupSqlApi.updateGroup(group.id, new UpdateGroup().version(groupSqlApi.getGroup(group.id, Opts.empty(), superPerson).version)
          .applicationRoles([new ApplicationGroupRole().applicationId(tofu.id).groupId(group.id).roles(roles)]),
          tofu.id, true, false, superuser, Opts.empty())
      }
      setRoles([ApplicationRoleType.APP_STRATEGY_EDIT])
    expect:
      featureKeys(chago) == ['tofu_tart'] as Set
      appNames(chago) == ['Tofu'] as Set
      others(chago).applicationStrategies == ['tofu'] as Set
    when: "the group keeps its permission on the application, with every role taken out of it"
      setRoles([])
      def keys = featureKeys(chago), names = appNames(chago), strategies = others(chago).applicationStrategies
    then:
      groupSqlApi.getGroup(group.id, Opts.opts(FillOpts.Acls), superPerson).applicationRoles*.roles == [[]]
      verifyAll {
        keys.isEmpty()
        names.isEmpty()
        strategies.isEmpty()
      }
  }

  def "a portfolio member with no permissions, and someone in no group, find nothing"() {
    expect:
      featureKeys(uni).isEmpty()
      appNames(uni).isEmpty()
      featureKeys(juad).isEmpty()
      appNames(juad).isEmpty()
  }

  def "features match their key or name, ignoring case"() {
    expect: "the name"
      featureKeys(superPerson, "OMU AND CO", bakery.id) == ['omu'] as Set
    and: "the key"
      featureKeys(superPerson, "${tag}_KEEP".toString()) == ['keep_silent'] as Set
  }

  def "a portfolio limits the search to it"() {
    expect:
      featureKeys(superPerson, tag, studio.id) == ['som_tum'] as Set
      appNames(superPerson, tag, studio.id) == ['Isaan'] as Set
    and: "a portfolio the person can't see finds nothing"
      featureKeys(orm, tag, studio.id).isEmpty()
      appNames(orm, tag, studio.id).isEmpty()
  }

  def "results stop at the maximum, and say there were more"() {
    when:
      def features = searchApi.findFeatures(superuser, tag, null, 2)
      def apps = searchApi.findApplications(superuser, tag, null, 3)
    then:
      features.items.size() == 2
      features.more
      apps.items.size() == 3
      !apps.more
  }

  def "each feature says where it is"() {
    when:
      def found = searchApi.findFeatures(orm.id.id, "keep silent", null, 5).items
    then:
      found.size() == 1
      found[0].applicationId == charSiu.id
      found[0].applicationName == charSiu.name
      found[0].portfolioId == bakery.id
      found[0].portfolioName == bakery.name
      found[0].valueType == FeatureValueType.BOOLEAN
  }

  def "an archived person finds nothing"() {
    given:
      def gone = new DbPerson.Builder().email("gone-${tag}@kwongpastry.com").name("Gone").build()
      database.save(gone)
      groupSqlApi.addPersonsToGroup(bakeryAdminGroup, [gone.id], superuser, Opts.empty())
    expect: "while they were active, they found the bakery's applications"
      !searchApi.findApplications(gone.id, tag, null, 5).items.isEmpty()
    when: "they are archived"
      gone.whenArchived = java.time.LocalDateTime.now()
      database.save(gone)
    then:
      searchApi.findApplications(gone.id, tag, null, 5).items.isEmpty()
      searchApi.findFeatures(gone.id, tag, null, 5).items.isEmpty()
  }

  def "a superuser finds every live one of the other kinds, in every portfolio"() {
    expect:
      others(superPerson) == [
        serviceAccounts      : ['bakery', 'studio'] as Set,
        portfolioStrategies  : ['bakery', 'studio'] as Set,
        applicationStrategies: ['char siu', 'tofu', 'isaan'] as Set,
        featureGroups        : ['char siu dev', 'char siu prod', 'tofu dev', 'isaan dev'] as Set,
        scheduledRollouts    : ['char siu dev', 'char siu prod', 'isaan dev'] as Set,
      ]
  }

  def "a portfolio admin finds all of their portfolio's, and none of another's"() {
    expect:
      others(ling) == [
        serviceAccounts      : ['bakery'] as Set,
        portfolioStrategies  : ['bakery'] as Set,
        applicationStrategies: ['char siu', 'tofu'] as Set,
        featureGroups        : ['char siu dev', 'char siu prod', 'tofu dev'] as Set,
        scheduledRollouts    : ['char siu dev', 'char siu prod'] as Set,
      ]
  }

  def "a role in one environment finds that environment's feature groups and rollouts, and its application's strategies"() {
    expect:
      others(orm) == [
        serviceAccounts      : ['bakery'] as Set,
        portfolioStrategies  : ['bakery'] as Set,
        applicationStrategies: ['char siu'] as Set,
        featureGroups        : ['char siu dev'] as Set,
        scheduledRollouts    : ['char siu dev'] as Set,
      ]
  }

  def "an application role finds that application's strategies, but no environment's groups or rollouts"() {
    expect:
      others(fiona) == [
        serviceAccounts      : ['bakery'] as Set,
        portfolioStrategies  : ['bakery'] as Set,
        applicationStrategies: ['tofu'] as Set,
        featureGroups        : [] as Set,
        scheduledRollouts    : [] as Set,
      ]
  }

  def "being in any group of a portfolio finds its service accounts and portfolio strategies, and no more"() {
    expect: "a member with no permissions"
      others(uni) == [
        serviceAccounts      : ['bakery'] as Set,
        portfolioStrategies  : ['bakery'] as Set,
        applicationStrategies: [] as Set,
        featureGroups        : [] as Set,
        scheduledRollouts    : [] as Set,
      ]
    and: "an environment permission with no roles adds nothing"
      others(kornaphat) == others(uni)
  }

  def "someone in no group finds none of the other kinds"() {
    expect:
      others(juad).values().every { it.isEmpty() }
  }

  def "a portfolio limits the other kinds to it too"() {
    expect:
      others(superPerson, studio.id) == [
        serviceAccounts      : ['studio'] as Set,
        portfolioStrategies  : ['studio'] as Set,
        applicationStrategies: ['isaan'] as Set,
        featureGroups        : ['isaan dev'] as Set,
        scheduledRollouts    : ['isaan dev'] as Set,
      ]
  }

  def "each of the other kinds says where it is"() {
    when:
      def group = searchApi.findFeatureGroups(orm.id.id, "fg char siu dev", null, 5).items
      def strategy = searchApi.findPortfolioStrategies(orm.id.id, "ps bakery", null, 5).items
    then:
      group.size() == 1
      group[0].environmentName == 'dev'
      group[0].applicationId == charSiu.id
      group[0].portfolioId == bakery.id
      strategy.size() == 1
      strategy[0].portfolioName == bakery.name
      strategy[0].applicationId == null
  }

  def "finding every kind at once finds what each kind finds alone"() {
    expect:
      [superPerson, ling, orm, fiona, uni, kornaphat, juad].every { person ->
        def id = person.id.id
        def all = searchApi.findAll(id, tag, null, 20)
        all.features == searchApi.findFeatures(id, tag, null, 20) &&
          all.applications == searchApi.findApplications(id, tag, null, 20) &&
          all.serviceAccounts == searchApi.findServiceAccounts(id, tag, null, 20) &&
          all.applicationStrategies == searchApi.findApplicationStrategies(id, tag, null, 20) &&
          all.portfolioStrategies == searchApi.findPortfolioStrategies(id, tag, null, 20) &&
          all.featureGroups == searchApi.findFeatureGroups(id, tag, null, 20) &&
          all.scheduledRollouts == searchApi.findScheduledRollouts(id, tag, null, 20)
      }
    and: "a portfolio limits it in the same way"
      searchApi.findAll(orm.id.id, tag, studio.id, 20).features.items.isEmpty()
      searchApi.findAll(superuser, tag, studio.id, 20).applications.items*.id == [isaan.id]
  }

  def "finding every kind at once works out only once what the person may see"() {
    when:
      List<String> sql
      LoggedSql.start()
      try {
        searchApi.findAll(orm.id.id, tag, null, 5)
      } finally {
        sql = LoggedSql.stop()
      }
    then: "their permissions are read once, not once for each of the seven kinds"
      sql.count { it.contains('from fh_acl') } == 1
  }
}
