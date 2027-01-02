package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.ebean.test.LoggedSql
import io.featurehub.db.FilterOptType
import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PortfolioApi
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbApplication
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.*
import org.apache.commons.lang3.RandomStringUtils
import spock.lang.Shared

class ApplicationSpec extends BaseSpec {
  @Shared PersonSqlApi personSqlApi
  @Shared DbPortfolio portfolio1
  @Shared DbPortfolio portfolio2
  @Shared DbPortfolio portfolio
  @Shared ApplicationSqlApi appApi
  @Shared EnvironmentSqlApi environmentSqlApi
  @Shared Person portfolioPerson
  @Shared Group p1AdminGroup
  @Shared PortfolioApi portfolioApi

  def setupSpec() {
    baseSetupSpec()

    personSqlApi = new PersonSqlApi(database, convertUtils, archiveStrategy, Mock(InternalGroupSqlApi))

    environmentSqlApi = new EnvironmentSqlApi(database, convertUtils, cacheSource, archiveStrategy,
      new InternalFeatureSqlApi(convertUtils,cacheSource,featureMessagingPublisher), Mock(WebhookEncryptionService))

    appApi = new ApplicationSqlApi(convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi))

    // go create a new person and then portfolios and add this person as a portfolio admin
    portfolioPerson = personSqlApi.createPerson("appspec@mailinator.com", "AppSpec", "appspec", superPerson.id.id, Opts.empty())

    portfolioApi = new PortfolioSqlApi(database, convertUtils, Mock(ArchiveStrategy))
    def p1 = portfolioApi.createPortfolio(new CreatePortfolio().name("p1-app-1"), Opts.empty(), superuser)
    def p2 = portfolioApi.createPortfolio(new CreatePortfolio().name("p1-app-2"), Opts.empty(), superuser)

    portfolio1 = Finder.findPortfolioById(p1.id);
    portfolio2 = Finder.findPortfolioById(p2.id);
    portfolio = portfolio1

    p1AdminGroup = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("envtest-appX").admin(true), superPerson)
  }

  def "i should be able to create, update, and delete an application"() {
    when: "i create an application"
      Application app =  appApi.createApplication(portfolio1.id, new CreateApplication().name("ghost").description("some desc"), superPerson)
    and: "i find it"
      List<Application> found = appApi.findApplications(portfolio1.id, 'ghost', null, Opts.empty(), superPerson, true)
    and: "i get the summary"
      ApplicationSummary summary = appApi.getApplicationSummary(app.id)
    and: "i update it"
      Application updated = appApi.updateApplication(app.id, app.name("ghosty"), Opts.empty())
    and: "i delete it"
      boolean deleted = appApi.deleteApplication(portfolio1.id, app.id)
    and: "i check for the application count after deletion"
      List<Application> afterDelete = appApi.findApplications(portfolio1.id, 'ghost', null, Opts.empty(), superPerson, true)
    and: "and with include archived on"
      List<Application> afterDeleteWithArchives = appApi.findApplications(portfolio1.id, 'ghost', null, Opts.opts(FillOpts.Archived), superPerson, true)
    then:
      found != null
      found.size() == 1
      app != null
      updated != null
      deleted == Boolean.TRUE
      afterDelete.size() == 0
      afterDeleteWithArchives.size() == 1
      summary.environmentCount == 0
      summary.featureCount == 0
      !summary.groupsHavePermission
      !summary.serviceAccountsHavePermission
  }


  def "I should be able to have two portfolios with the same application name"() {
    when: "i have and application in each portfolio with different names"
        Application p1App =  appApi.createApplication(portfolio1.id, new CreateApplication().name("dupe-name1").description("some desc"), superPerson)
        Application p2App =  appApi.createApplication(portfolio2.id, new CreateApplication().name("dupe-name2").description("some desc"), superPerson)
    and: "i rename the second to the same as the first"
      def app2 = appApi.updateApplication(p2App.id, p2App.name("dupe-name1"), Opts.empty())
    then:
        app2.name == 'dupe-name1'
  }


  def "a person who is a member of an environment can see applications in an environment"() {
    when: "i create two applications"
      def app1 = appApi.createApplication(portfolio1.id, new CreateApplication().name("envtest-app1").description("some desc"), superPerson)
      def app2 = appApi.createApplication(portfolio1.id, new CreateApplication().name("envtest-app2").description("some desc"), superPerson)
    and: "a load-all override can find them"
      List<Application> superuserFoundApps = appApi.findApplications(portfolio1.id, 'envtest-app', null, Opts.empty(), superPerson, true)
    and: "i create a new user who has no group access"
      def user = new DbPerson.Builder().email("envtest-appX@featurehub.io").name("Irina").build();
      database.save(user)
      def person = convertUtils.toPerson(user)
    and: "this person cannot see any apps"
      def notInAnyGroupsAccess = appApi.findApplications(portfolio1.id, 'envtest-app', null, Opts.empty(), person, false)
    and: "then we give them access to a portfolio group that still has no access"
      Group group = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("envtest-appX1"), superPerson)
      group = groupSqlApi.addPersonsToGroup(group.id, [person.id.id], superuser, Opts.opts(FillOpts.Members))
      def portfoliosNoPerms = portfolioApi.findPortfolios(null, SortOrder.ASC, Opts.opts(FillOpts.Applications), person.id.id)
    and: "someone else is in another group (not the superuser, whose admin group has a role in every application)"
      def otherUser = new DbPerson.Builder().email("envtest-other@featurehub.io").name("Fiona").build()
      database.save(otherUser)
      def otherPerson = convertUtils.toPerson(otherUser)
      Group otherGroup = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("envtest-appOther"), superPerson)
      otherGroup = groupSqlApi.addPersonsToGroup(otherGroup.id, [otherPerson.id.id], superuser, Opts.opts(FillOpts.Members))
    and: "with no environment access the two groups have no visibility to applications"
      def stillNotInAnyGroupsPerson = appApi.findApplications(portfolio1.id, 'envtest-app', null, Opts.empty(), person, false)
      def stillNotInAnyGroupsOther = appApi.findApplications(portfolio1.id, 'envtest-app', null, Opts.empty(), otherPerson, false)
      def summaryApp1NoPerms = appApi.getApplicationSummary(app1.id)
    and: "i add an environment to each application and add group permissions"
      def app1Env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("dev"), app1.id, superPerson)
      def app2Env1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("dev"), app2.id, superPerson)
      group = groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group.version).environmentRoles([
	      new EnvironmentGroupRole().environmentId(app1Env1.id).roles([RoleType.READ]),
	      new EnvironmentGroupRole().environmentId(app2Env1.id).roles([RoleType.READ])
      ]), null, true, true, superuser, Opts.opts(FillOpts.Members))
      otherGroup = groupSqlApi.updateGroup(otherGroup.id, new UpdateGroup().version(otherGroup.version).environmentRoles([
	      new EnvironmentGroupRole().environmentId(app1Env1.id).roles([RoleType.READ])
      ]), null, true, true, superuser, Opts.opts(FillOpts.Members))
      def summaryApp1Perms = appApi.getApplicationSummary(app1.id)
      def portfoliosPerms = portfolioApi.findPortfolios(null, SortOrder.ASC, Opts.opts(FillOpts.Applications), person.id.id)
    and: "person should now be able to see two groups"
      def shouldSeeTwoAppsPerson = appApi.findApplications(portfolio1.id, 'envtest-app', null, Opts.empty(), person, false)
    and: "the other person should now be able to see 1 application"
      def shouldSeeOneAppOther = appApi.findApplications(portfolio1.id, 'envtest-app', null, Opts.empty(), otherPerson, false)
    then:
      portfoliosNoPerms[0].applications.size() == 0
      portfoliosPerms[0].applications.size() > 0
      notInAnyGroupsAccess.size() == 0
      stillNotInAnyGroupsPerson.size() == 0
      stillNotInAnyGroupsOther.size() == 0
      superuserFoundApps.size() == 2
      shouldSeeTwoAppsPerson.size() == 2
      shouldSeeOneAppOther.size() == 1
      !summaryApp1NoPerms.groupsHavePermission
      summaryApp1NoPerms.environmentCount == 0
      summaryApp1Perms.groupsHavePermission
      summaryApp1Perms.environmentCount == 1
  }

  def "i cannot create two applications with the same name"() {
    when: "i create two applications with the same name"
      appApi.createApplication(portfolio1.id, new CreateApplication().name("ghost1").description("some desc"), superPerson)
      appApi.createApplication(portfolio1.id, new CreateApplication().name("ghost1").description("some desc"), superPerson)
    then:
      thrown ApplicationApi.DuplicateApplicationException
  }

  def "i cannot update two applications to the same name"() {
    when: "i create two applications with the same name"
      appApi.createApplication(portfolio1.id, new CreateApplication().name("ghost1").description("some desc"), superPerson)
      def app2 = appApi.createApplication(portfolio1.id, new CreateApplication().name("ghost2").description("some desc"), superPerson)
      app2.name("ghost1")
      appApi.updateApplication(app2.id, app2, Opts.empty())
    then:
      thrown ApplicationApi.DuplicateApplicationException
  }

  def "i can create two applications with the same name in two different portfolios"() {
    when: "i create two applications with the same name"
      appApi.createApplication(portfolio1.id, new CreateApplication().name("ghost2").description("some desc"), superPerson)
      appApi.createApplication(portfolio2.id, new CreateApplication().name("ghost2").description("some desc"), superPerson)
    then:
      appApi.findApplications(portfolio1.id, "ghost2", null, Opts.empty(), superPerson, true)
  }

  def "two applications in the same group can have create/feature permissions"() {
    given: "i create two applications"
      def app1 = appApi.createApplication(portfolio1.id, new CreateApplication().name("loicoudot 1").description("some desc"), superPerson)
      def app2 = appApi.createApplication(portfolio1.id, new CreateApplication().name("loicoudot 2").description("some desc"), superPerson)
    and: "i have a new group"
      def group = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("loicoudot"), superPerson)
    when:
      def group1 = groupSqlApi.updateGroup(group.id,
        new UpdateGroup().version(group.version).applicationRoles([new ApplicationGroupRole().applicationId(app1.id).roles([ApplicationRoleType.FEATURE_EDIT])]),
        app1.id,
        true, false, superuser, Opts.opts(FillOpts.Acls))
    and:
      def group2 = groupSqlApi.getGroup(group1.id, Opts.empty(), superPerson)
      group2.applicationRoles.add(new ApplicationGroupRole().applicationId(app2.id).roles([ApplicationRoleType.FEATURE_EDIT]))
      def group3 = groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group2.version).applicationRoles(group2.applicationRoles), app2.id, true, false,
        superuser, Opts.opts(FillOpts.Acls))
    and: "i delete the role but just from application 2"
      def group4 = groupSqlApi.getGroup(group1.id, Opts.empty(), superPerson)
      def group5 = groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group4.version), app2.id, true, false,
        superuser, Opts.opts(FillOpts.Acls))
    then:
      group3.applicationRoles.size() == 2
      group3.applicationRoles.find({it.applicationId == app1.id}).roles.contains(ApplicationRoleType.FEATURE_EDIT)
      group3.applicationRoles.find({it.applicationId == app2.id}).roles.contains(ApplicationRoleType.FEATURE_EDIT)
      group5.applicationRoles.size() == 1
      group5.applicationRoles.find({it.applicationId == app2.id}) == null
  }

  def "the auto-created portfolio group has feature create/edit permissions"() {
    given: "i create an application"
      def app1 = appApi.createApplication(portfolio1.id,
        new CreateApplication().name("irinas-perm-create1").description("perm-create"), superPerson)
    when: "i convert the portfolio group to a model"
      def group = groupSqlApi.getGroup(adminGroup.id, Opts.opts(FillOpts.Acls).add(FilterOptType.Application, app1.id), superPerson)
    then:
      group.applicationRoles.find({ it.applicationId == app1.id }).roles.containsAll([ApplicationRoleType.FEATURE_EDIT_AND_DELETE,
                                                                                      ApplicationRoleType.FEATURE_CREATE])
  }

  def "application groups can store multiple Acls"() {
    given: "i create an application"
      def app1 = appApi.createApplication(portfolio1.id, new CreateApplication().name("perm-create1").description("perm-create"), superPerson)
    and: "i have a new group"
      def createdGroup = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("perm-create-group"), superPerson)
    and: "create a new person to join the group"
      def deepme = new DbPerson.Builder().email("dj-deepme@featurehub.io").name("DJ DeepMe").build()
      database.save(deepme)
      def personIsCreator0 = appApi.personIsFeatureCreator(app1.id, deepme.id)
      def personIsEditor0 = appApi.personIsFeatureEditor(app1.id, deepme.id)
      groupSqlApi.addPersonsToGroup(createdGroup.id, [deepme.id],superuser, Opts.empty())
      def group = createdGroup.addMembersItem(new Person().id(new PersonId().id(deepme.id)))
    when: "i add create permissions for the app to the group"
      def groupWithCreatePerms = groupSqlApi.updateGroup(group.id,
        new UpdateGroup().version(group.version).applicationRoles([new ApplicationGroupRole().applicationId(app1.id).roles([ApplicationRoleType.FEATURE_CREATE])]),
        app1.id,
        true, false, superuser, Opts.opts(FillOpts.Acls))
      def creators1 = appApi.findFeatureCreators(app1.id)
      def editors1 = appApi.findFeatureEditors(app1.id)
      def personIsCreator1 = appApi.personIsFeatureCreator(app1.id, deepme.id)
      def personIsEditor1 = appApi.personIsFeatureEditor(app1.id, deepme.id)
    and: "i add edit permissions"
      def group2 = groupSqlApi.getGroup(group.id, Opts.opts(FillOpts.Acls).add(FilterOptType.Application, app1.id), superPerson)
      group2.applicationRoles[0].roles.add(ApplicationRoleType.FEATURE_EDIT_AND_DELETE)
      def groupWithEditAndCreatePerms = groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group2.version).applicationRoles(group2.applicationRoles), app1.id,
        true, false, superuser, Opts.opts(FillOpts.Acls))
      def creators2 = appApi.findFeatureCreators(app1.id)
      def editors2 = appApi.findFeatureEditors(app1.id)
      def personIsCreator2 = appApi.personIsFeatureCreator(app1.id, deepme.id)
      def personIsEditor2 = appApi.personIsFeatureEditor(app1.id, deepme.id)
    and: "i remove the create role"
      def group3 = groupSqlApi.getGroup(group.id, Opts.opts(FillOpts.Acls).add(FilterOptType.Application, app1.id), superPerson)
      group3.applicationRoles[0].roles.removeIf { it == ApplicationRoleType.FEATURE_EDIT_AND_DELETE }
      def groupWithEditPerms = groupSqlApi.updateGroup(group.id,
        new UpdateGroup().version(group3.version).applicationRoles(group3.applicationRoles), app1.id, true, false, superuser, Opts.opts(FillOpts.Acls))
      def creators3 = appApi.findFeatureCreators(app1.id)
      def editors3 = appApi.findFeatureEditors(app1.id)
      def personIsCreator3 = appApi.personIsFeatureCreator(app1.id, deepme.id)
      def personIsEditor3 = appApi.personIsFeatureEditor(app1.id, deepme.id)
    then:
      groupWithCreatePerms.applicationRoles.find({it.applicationId == app1.id}).roles.containsAll([ApplicationRoleType.FEATURE_CREATE])
      groupWithEditAndCreatePerms.applicationRoles.find({it.applicationId == app1.id}).roles.containsAll([ApplicationRoleType.FEATURE_CREATE, ApplicationRoleType.FEATURE_EDIT_AND_DELETE])
      !groupWithEditPerms.applicationRoles.find({it.applicationId == app1.id}).roles.containsAll([ApplicationRoleType.FEATURE_EDIT_AND_DELETE])
      // admin group always has the superadmin in it with a creator + edit role
      creators1.size() == 2
      creators1.contains(deepme.id)
      editors1.size() == 1
      !editors1.containsAll(deepme.id)
      creators2.size() == 2
      editors2.size() == 2
      editors2.containsAll(deepme.id)
      creators3.size() == 2
      editors3.size() == 1
      !personIsCreator0
      personIsCreator1
      personIsCreator2
      personIsCreator3
      !personIsEditor0
      !personIsEditor1
      !personIsEditor3
      personIsEditor2
  }

  // based on this article: https://en.wikipedia.org/wiki/Ukrainian_surnames#Cossack_names
  def "i create an application and give different people access and confirm they have reader access"() {
    given: "i create one Plaksa who cannot access anything"
      def plaska = new DbPerson.Builder().email("plaksa-app1@featurehub.io").name("Plaksa").build()
      database.save(plaska)
      def plaskaNoAccess = convertUtils.toPerson(plaska)
    and: "i create one Prilipko who is a portfolio admin"
      def prilipko = new DbPerson.Builder().email("prilipko-port-mgr@mailinator.com").name("Prilipko").build()
      database.save(prilipko)
      def prilipkoPortfolioAdmin = convertUtils.toPerson(prilipko)
      def g = groupSqlApi.getGroup(p1AdminGroup.id, Opts.opts(FillOpts.Members), superPerson)
      groupSqlApi.addPersonsToGroup(g.id, [prilipkoPortfolioAdmin.id.id], superuser,Opts.empty())
    and: "I create a new portfolio group and add in Golodryga by he has no permission to an application"
      def golodryga = new DbPerson.Builder().email("Golodryga@m.com").name("Golodryga").build()
      database.save(golodryga)
      def golodrygaPortfolioMemberButNoApplicationAccess = convertUtils.toPerson(golodryga)
      groupSqlApi.createGroup(portfolio1.id,
        new CreateGroup().name("Twitchy Group"), superPerson)
//        new CreateGroup().name("Twitchy Group").members([golodrygaPortfolioMemberButNoApplicationAccess]), superPerson)
    and: "I create a new portfolio group and add in Sverbylo and give her read access to production"
      def sverbylo = new DbPerson.Builder().email("sverbylo@m.com").name("Sverbylo").build()
      database.save(sverbylo)
      def sverbyloHasReadAccess = convertUtils.toPerson(sverbylo)
      def iGroup = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("Itchy Group"), superPerson)
      iGroup = groupSqlApi.addPersonsToGroup(iGroup.id, [sverbyloHasReadAccess.id.id], superuser,Opts.empty())
    when: "i create a new application"
      def newApp = appApi.createApplication(portfolio1.id, new CreateApplication().description("x").name("app-perm-check-appl1"), superPerson)
    and: "a new environment"
      def env = environmentSqlApi.create(new CreateEnvironment().description("x").name("production").production(true), newApp.id, superPerson)
    and: "i grant the iGroup access to it"
      groupSqlApi.updateGroup(iGroup.id, new UpdateGroup().version(iGroup.version).environmentRoles(
        [new EnvironmentGroupRole().roles([RoleType.READ]).environmentId(env.id)]), null, false, true, superuser, Opts.empty())
    then: "Prilipko is a portfolio admin and can see read the application even with no app direct access"
      appApi.personIsFeatureReader(newApp.id, prilipkoPortfolioAdmin.id.id)
     and: "Golodryga cannot see the application's features"
      !appApi.personIsFeatureReader(newApp.id, golodrygaPortfolioMemberButNoApplicationAccess.id.id)
     and: "Irina can see the features because she is the superuser"
      appApi.personIsFeatureReader(newApp.id, superPerson.id.id)
     and: "Plaska cannot see the features because she is not even a portfolio member"
      !appApi.personIsFeatureReader(newApp.id, plaskaNoAccess.id.id)
     and: "Sverbylo can see the features because she was given read access to the production environment in the application"
      appApi.personIsFeatureReader(newApp.id, sverbyloHasReadAccess.id.id)
     and: "Prilipko, Sverbylo are in feature readers list" // Irina is added by the MR layer
      appApi.findFeatureReaders(newApp.id).containsAll([sverbyloHasReadAccess.id.id, prilipkoPortfolioAdmin.id.id])
     and: "Golodryga and Plaska are not"
       !appApi.findFeatureReaders(newApp.id).contains(golodrygaPortfolioMemberButNoApplicationAccess.id.id)
       !appApi.findFeatureReaders(newApp.id).contains(plaskaNoAccess.id.id)
  }

  // =========================================================================
  // ApplicationSqlApi — personIsFeatureCreatorInPortfolio / personIsFeatureReaderInPortfolio
  // =========================================================================

  def "personIsFeatureCreatorInPortfolio returns true for a person with feature creator role"() {
    given: "a regular user"
      def person = personSqlApi.createPerson(
        RandomStringUtils.randomAlphabetic(8) + "@test.com", "Test User",
        "pass", superPerson.id.id, Opts.empty())
      def app1 = appApi.createApplication(portfolio1.id, new CreateApplication().description("x").name(RandomStringUtils.randomAlphabetic(10)), superPerson)
    and: "a group with feature creator role in app1"
      def group = groupSqlApi.createGroup(portfolio.id,
        new CreateGroup().name("creators-" + RandomStringUtils.randomAlphabetic(6)).admin(false),
        superPerson)
      groupSqlApi.addPersonsToGroup(group.id, [person.id.id], superuser,Opts.empty())
      groupSqlApi.updateGroup(group.id,
        new UpdateGroup().version(group.version).applicationRoles([
          new ApplicationGroupRole().applicationId(app1.id).roles([ApplicationRoleType.FEATURE_EDIT])
        ]), app1.id, true, false, superuser, Opts.opts(FillOpts.Acls))
    when:
      def result = appApi.personIsFeatureCreatorInPortfolio(portfolio.id, person.id.id)
    then:
      result == true
  }

  def "personIsFeatureCreatorInPortfolio returns false for a person with no roles"() {
    given:
      def person = personSqlApi.createPerson(
        RandomStringUtils.randomAlphabetic(8) + "@noaccess.com", "No Access",
        "pass", superPerson.id.id, Opts.empty())
    when:
      def result = appApi.personIsFeatureCreatorInPortfolio(portfolio.id, person.id.id)
    then:
      result == false
  }

  def "personIsFeatureReaderInPortfolio returns true for a person with any application role"() {
    given: "a user with a read-level role"
      def app1 = appApi.createApplication(portfolio1.id, new CreateApplication().description("x").name(RandomStringUtils.randomAlphabetic(10)), superPerson)
      def person = personSqlApi.createPerson(
        RandomStringUtils.randomAlphabetic(8) + "@reader.com", "Reader",
        "pass", superPerson.id.id, Opts.empty())
      def group = groupSqlApi.createGroup(portfolio.id,
        new CreateGroup().name("readers-" + RandomStringUtils.randomAlphabetic(6)).admin(false),
        superPerson)
      group = groupSqlApi.addPersonsToGroup(group.id, [person.id.id],superuser, Opts.empty())
      groupSqlApi.updateGroup(group.id,
        new UpdateGroup().version(group.version).applicationRoles([
          new ApplicationGroupRole().applicationId(app1.id).roles([ApplicationRoleType.FEATURE_EDIT])
        ]), app1.id, true, false, superuser, Opts.opts(FillOpts.Acls))
    when:
      def result = appApi.personIsFeatureReaderInPortfolio(portfolio.id, person.id.id)
    then:
      result == true
  }

  def "personIsFeatureReaderInPortfolio returns false for a person with no roles"() {
    given:
      def person = personSqlApi.createPerson(
        RandomStringUtils.randomAlphabetic(8) + "@none.com", "None",
        "pass", superPerson.id.id, Opts.empty())
    when:
      def result = appApi.personIsFeatureReaderInPortfolio(portfolio.id, person.id.id)
    then:
      result == false
  }

  /** a portfolio with an administrators' group, and this many applications, each with an environment */
  private Portfolio withApplications(String name, int applications) {
    def p = portfolioApi.createPortfolio(new CreatePortfolio().name(name).description("x"), Opts.empty(), superuser)
    groupSqlApi.createGroup(p.id, new CreateGroup().name("$name admins").admin(true), superPerson)
    applications.times {
      def app = appApi.createApplication(p.id, new CreateApplication().name("always wonder $it").description("x"), superPerson)
      environmentSqlApi.create(new CreateEnvironment().description("x").name("dev"), app.id, superPerson)
    }
    return p
  }

  @CompileStatic
  private static List<UUID> applicationIds(Portfolio p) {
    return new QDbApplication().portfolio.id.eq(p.id).orderBy().name.asc().findIds()
  }

  @CompileStatic
  private static UUID environmentId(UUID application) {
    return new QDbEnvironment().parentApplication.id.eq(application).findIds()[0]
  }

  private Group adminsOf(Portfolio p) {
    return groupSqlApi.getGroup(adminGroupId(p), Opts.empty(), superPerson)
  }

  @CompileStatic
  private static UUID adminGroupId(Portfolio p) {
    return new QDbGroup().owningPortfolio.id.eq(p.id).adminGroup.isTrue().findOne().id
  }

  private UUID personIn(String name, Group... groups) {
    def person = new DbPerson.Builder().email("${name}@kwongpastry.example").name(name).build()
    database.save(person)
    groups.each { groupSqlApi.addPersonsToGroup(it.id, [person.id], superuser, Opts.empty()) }
    return person.id
  }

  /** [applications, groups] that they are told each portfolio has, having checked it is as many as they are listed */
  private Map<String, List<Integer>> counts(String filter, UUID person) {
    def counted = portfolioApi.findPortfolios(filter, SortOrder.ASC, Opts.opts(FillOpts.PortfolioCounts), person)
    def listed = portfolioApi.findPortfolios(filter, SortOrder.ASC, Opts.opts(FillOpts.Applications, FillOpts.Groups), person)
    assert counted*.id == listed*.id
    assert counted*.applicationCount == listed*.applications*.size()
    assert counted*.groupCount == listed*.groups*.size()
    assert counted.every { it.applications.empty && it.groups.empty }
    assert listed.every { it.applicationCount == null && it.groupCount == null }
    return counted.collectEntries { [it.name, [it.applicationCount, it.groupCount]] }
  }

  def "portfolios come with how many applications and groups they have, without archived ones, when it is asked for"() {
    given:
      def pastry = withApplications("counted kwong pastry", 3)
      withApplications("counted omu&co", 1)
      portfolioApi.createPortfolio(new CreatePortfolio().name("counted tofu").description("x"), Opts.empty(), superuser)
      def closed = groupSqlApi.createGroup(pastry.id, new CreateGroup().name("bakers"), superPerson)
    expect:
      counts("counted", superuser) == ["counted kwong pastry": [3, 2], "counted omu&co": [1, 1], "counted tofu": [0, 0]]
      counts("counted omu", superuser) == ["counted omu&co": [1, 1]]
      counts("nothing is called this", superuser) == [:]
    when: "an application and a group are archived"
      appApi.deleteApplication(pastry.id, applicationIds(pastry)[0])
      groupSqlApi.deleteGroup(closed.id)
    then:
      counts("counted kwong", superuser) == ["counted kwong pastry": [2, 1]]
  }

  def "someone is only told of as many applications as they can see"() {
    given: "two portfolios of three applications"
      def pastry = withApplications("seen kwong pastry", 3)
      def omu = withApplications("seen omu&co", 3)
      def group = { Portfolio p, String name -> groupSqlApi.createGroup(p.id, new CreateGroup().name(name), superPerson) }
      def apps = applicationIds(pastry)
    and: "a group that reads the environments of two applications, one that also manages an application, and one with nothing"
      def bakers = group(pastry, "bakers"), editors = group(pastry, "editors"), nothing = group(omu, "nothing")
      groupSqlApi.updateGroup(bakers.id, new UpdateGroup().version(bakers.version).environmentRoles(apps[0..1].collect {
        new EnvironmentGroupRole().environmentId(environmentId(it)).roles([RoleType.READ])
      }), null, true, true, superuser, Opts.empty())
      groupSqlApi.updateGroup(editors.id, new UpdateGroup().version(editors.version)
        .environmentRoles([new EnvironmentGroupRole().environmentId(environmentId(apps[1])).roles([RoleType.READ])])
        .applicationRoles([new ApplicationGroupRole().groupId(editors.id).applicationId(apps[2]).roles([ApplicationRoleType.FEATURE_EDIT])]),
        null, true, true, superuser, Opts.empty())
      def omuAdmins = adminsOf(omu)
    and:
      def ling = personIn("ling-seen", bakers), orm = personIn("orm-seen", bakers, editors)
      def juad = personIn("juad-seen", nothing), fiona = personIn("fiona-seen", bakers, omuAdmins), abu = personIn("abu-seen")
    expect: "an application reached in two ways is counted once"
      counts("seen", superuser) == ["seen kwong pastry": [3, 3], "seen omu&co": [3, 2]]
      counts("seen", ling) == ["seen kwong pastry": [2, 3]]
      counts("seen", orm) == ["seen kwong pastry": [3, 3]]
      counts("seen", juad) == ["seen omu&co": [0, 2]]
      counts("seen", fiona) == ["seen kwong pastry": [2, 3], "seen omu&co": [3, 2]]
      counts("seen", abu) == [:]
    when: "a group is archived, what it gave isn't counted any more"
      groupSqlApi.deleteGroup(editors.id)
    then:
      counts("seen", orm) == ["seen kwong pastry": [2, 2]]
  }

  def "someone with only an application role finds that application, with its environments, and no others"() {
    given: "two portfolios, and an application that has no environments yet"
      def pastry = withApplications("found kwong pastry", 3)
      def omu = withApplications("found omu&co", 1)
      def bare = appApi.createApplication(pastry.id, new CreateApplication().name("isaan").description("x"), superPerson)
      def apps = applicationIds(pastry).findAll { it != bare.id }
      environmentSqlApi.create(new CreateEnvironment().description("x").name("prod"), apps[0], superPerson)
    and: "a group with a role in two of the applications, and a group that reads an environment of one of them"
      def strategists = groupSqlApi.createGroup(pastry.id, new CreateGroup().name("strategists"), superPerson)
      def readers = groupSqlApi.createGroup(pastry.id, new CreateGroup().name("readers"), superPerson)
      groupSqlApi.updateGroup(strategists.id, new UpdateGroup().version(strategists.version).applicationRoles([apps[0], bare.id].collect {
        new ApplicationGroupRole().groupId(strategists.id).applicationId(it).roles([ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE])
      }), null, true, true, superuser, Opts.empty())
      groupSqlApi.updateGroup(readers.id, new UpdateGroup().version(readers.version).environmentRoles([
        new EnvironmentGroupRole().environmentId(environmentId(apps[0])).roles([RoleType.READ])]), null, true, true, superuser, Opts.empty())
    and: "ling has only the application role, orm has both, and juad is in neither group"
      def ling = personIn("ling-found", strategists), orm = personIn("orm-found", strategists, readers), juad = personIn("juad-found")
      def found = { UUID person, UUID portfolio = pastry.id, String filter = null, SortOrder order = SortOrder.ASC ->
        appApi.findApplications(portfolio, filter, order, Opts.opts(FillOpts.Environments, FillOpts.Features),
          convertUtils.toPerson(convertUtils.byPerson(person)), false)
      }
    expect: "each application once, with all of its environments"
      found(ling)*.id == [apps[0], bare.id]
      found(ling)[0].environments*.name as Set == ["dev", "prod"] as Set
      found(ling)[1].environments.isEmpty()
      found(orm)*.id == [apps[0], bare.id]
      found(orm)[0].environments*.name as Set == ["dev", "prod"] as Set
    and: "the filter, the order and the portfolio still count"
      found(ling, pastry.id, "isaan")*.id == [bare.id]
      found(ling, pastry.id, null, SortOrder.DESC)*.id == [bare.id, apps[0]]
      found(ling, omu.id).isEmpty()
      found(juad).isEmpty()
    when: "the group with the role is deleted"
      groupSqlApi.deleteGroup(strategists.id)
    then: "what it gave isn't found any more"
      found(ling).isEmpty()
      found(orm)*.id == [apps[0]]
  }

  def "an application permission with no roles in it doesn't let someone find the application"() {
    given: "ling is in a group that can edit an application's strategies"
      def tofu = withApplications("roleless tofu", 1)
      def app = applicationIds(tofu)[0]
      def strategists = groupSqlApi.createGroup(tofu.id, new CreateGroup().name("strategists"), superPerson)
      def setRoles = { List<ApplicationRoleType> roles ->
        def group = groupSqlApi.getGroup(strategists.id, Opts.empty(), superPerson)
        groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group.version).applicationRoles([
          new ApplicationGroupRole().groupId(group.id).applicationId(app).roles(roles)]), null, true, true, superuser, Opts.empty())
      }
      setRoles([ApplicationRoleType.APP_STRATEGY_EDIT])
      def ling = personIn("ling-roleless", strategists)
      def found = {
        appApi.findApplications(tofu.id, null, SortOrder.ASC, Opts.empty(), convertUtils.toPerson(convertUtils.byPerson(ling)), false)*.id
      }
      def counted = {
        portfolioApi.findPortfolios("roleless tofu", SortOrder.ASC, Opts.opts(FillOpts.PortfolioCounts), ling)*.applicationCount
      }
    expect:
      found() == [app]
      counted() == [1]
    when: "the group keeps its permission on the application, with every role taken out of it"
      setRoles([])
    then:
      groupSqlApi.getGroup(strategists.id, Opts.opts(FillOpts.Acls), superPerson).applicationRoles*.roles == [[]]
      found() == []
      counted() == [0]
  }

  def "an application permission with no roles in it doesn't let someone read the application's features"() {
    given: "ling is in a group that can edit an application's strategies"
      def tofu = withApplications("unread tofu", 1)
      def app = applicationIds(tofu)[0]
      def strategists = groupSqlApi.createGroup(tofu.id, new CreateGroup().name("strategists"), superPerson)
      def setRoles = { List<ApplicationRoleType> roles ->
        def group = groupSqlApi.getGroup(strategists.id, Opts.empty(), superPerson)
        groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group.version).applicationRoles([
          new ApplicationGroupRole().groupId(group.id).applicationId(app).roles(roles)]), null, true, true, superuser, Opts.empty())
      }
      setRoles([ApplicationRoleType.APP_STRATEGY_EDIT])
      def ling = personIn("ling-unread", strategists)
    expect:
      appApi.personIsFeatureReader(app, ling)
      appApi.personIsFeatureReaderInPortfolio(tofu.id, ling)
      appApi.findFeatureReaders(app).contains(ling)
    when: "the group keeps its permission on the application, with every role taken out of it"
      setRoles([])
      def kept = groupSqlApi.getGroup(strategists.id, Opts.opts(FillOpts.Acls), superPerson).applicationRoles*.roles
      def reader = appApi.personIsFeatureReader(app, ling)
      def readerInPortfolio = appApi.personIsFeatureReaderInPortfolio(tofu.id, ling)
      def readers = appApi.findFeatureReaders(app)
    then:
      kept == [[]]
      verifyAll {
        !reader
        !readerInPortfolio
        !readers.contains(ling)
      }
  }

  def "an environment permission with no roles in it (#roles) doesn't make someone a reader in the portfolio"() {
    given: "orm is in a group with a role in one environment"
      def pastry = withApplications("unread pastry ${roles == null}", 1)
      def app = applicationIds(pastry)[0]
      def readers = groupSqlApi.createGroup(pastry.id, new CreateGroup().name("readers"), superPerson)
      groupSqlApi.updateGroup(readers.id, new UpdateGroup().version(readers.version).environmentRoles([
        new EnvironmentGroupRole().environmentId(environmentId(app)).roles([RoleType.READ])]), null, true, true, superuser, Opts.empty())
      def orm = personIn("orm-unread-${roles == null}", readers)
    expect:
      appApi.personIsFeatureReaderInPortfolio(pastry.id, orm)
      appApi.personIsFeatureReader(app, orm)
    when: "there is no role left in it (Oracle keeps an empty one as null)"
      database.sqlUpdate("update fh_acl set roles = :roles where group_id = :group")
        .setParameter("roles", roles).setParameter("group", readers.id).execute()
      def readerInPortfolio = appApi.personIsFeatureReaderInPortfolio(pastry.id, orm)
    then:
      !readerInPortfolio
    and: "nor a reader of the application, or someone with permissions in it"
      !appApi.personIsFeatureReader(app, orm)
      !appApi.findFeatureReaders(app).contains(orm)
      appApi.findApplicationPermissions(app, orm).environments.isEmpty()
    where:
      roles << ["", null]
  }

  def "counting takes as many queries for one portfolio as for many"() {
    given:
      def admins = (1..4).collect { adminsOf(withApplications("queried $it", 2)) }
      def ling = personIn("ling-queried", admins as Group[])
      def queries = { String filter, UUID person ->
        LoggedSql.start()
        def found = portfolioApi.findPortfolios(filter, SortOrder.ASC, Opts.opts(FillOpts.PortfolioCounts), person)
        def sql = LoggedSql.stop()
        assert found*.applicationCount.every { it == 2 }
        return [found.size(), sql.size()]
      }
    when:
      def one = [superuser, ling].collect { queries("queried 1", it) }
      def many = [superuser, ling].collect { queries("queried", it) }
    then:
      one*.get(0) == [1, 1]
      many*.get(0) == [4, 4]
      many*.get(1) == one*.get(1)
      one*.get(1).every { it > 0 }
  }
}
