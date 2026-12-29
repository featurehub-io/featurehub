package io.featurehub.db.services


import io.featurehub.db.FilterOptType
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.Application
import io.featurehub.mr.model.ApplicationGroupRole
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.PortfolioGroupRoleType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.SortOrder
import io.featurehub.mr.model.UpdateGroup
import spock.lang.Shared

import java.time.LocalDateTime

class GroupSpec extends BaseSpec {
  @Shared PortfolioSqlApi portfolioApi
  @Shared DbPerson user
  @Shared Portfolio commonPortfolio
  @Shared Application commonApplication1
  @Shared Application commonApplication2
  @Shared ApplicationSqlApi applicationSqlApi
  @Shared EnvironmentSqlApi environmentSqlApi
  @Shared Environment env1App1
  @Shared Group portfolioAdminGroup
  PersonSqlApi personApi
  Conversions conversions

  def setupSpec() {
    baseSetupSpec()

    portfolioApi = new PortfolioSqlApi(database, convertUtils, archiveStrategy)
    environmentSqlApi = new EnvironmentSqlApi(database, convertUtils, Mock(CacheSource), archiveStrategy, internalFeatureApi, Mock(WebhookEncryptionService))

    user = dbSuperPerson

    applicationSqlApi = new ApplicationSqlApi(convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi))
    commonPortfolio = portfolioApi.createPortfolio(new CreatePortfolio().name("acl common portfolio"), Opts.empty(), superuser)
    commonApplication1 = applicationSqlApi.createApplication(commonPortfolio.id, new CreateApplication().name("acl common app").description("acl common app"), superPerson)
    env1App1 = environmentSqlApi.create(new CreateEnvironment().description("x").name("acl common app env1"), commonApplication1.id, superPerson)
    commonApplication2 = applicationSqlApi.createApplication(commonPortfolio.id, new CreateApplication().name("acl common app2").description("acl common app2"), superPerson)

    portfolioAdminGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name("admin group").admin(true), superPerson)
  }

  def setup() {
    personApi = new PersonSqlApi(database, convertUtils, archiveStrategy, groupSqlApi)
    conversions = new ConvertUtils(Mock(WebhookEncryptionService))
  }

  def "group ACL filtering by application works as expected"() {
    given: "i have a second application"
      def app2 = applicationSqlApi.createApplication(commonPortfolio.id, new CreateApplication().name("acl-test-filter").description("acl test filter"), superPerson)
    and: "i have an environment in the second application"
      def env2 = environmentSqlApi.create(new CreateEnvironment().name("acl-test-filter-env").description("acl-test-filter-env"), app2.id, superPerson)
    and: "create a new group"
      def group = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name("acl-test-filter-group"), superPerson)
    and: "i create permissions in the group for both environments"
      def groupUpdated = groupSqlApi.updateGroup(group.id, new UpdateGroup().version(group.version).environmentRoles([
        new EnvironmentGroupRole().environmentId(env1App1.id).roles([RoleType.UNLOCK]),
        new EnvironmentGroupRole().environmentId(env2.id).roles([RoleType.CHANGE_VALUE])
      ]), null,
        false, true, superuser, Opts.opts(FillOpts.Acls))
    when: "i ask for the permissions only for application 2"
      def groupApp2 = groupSqlApi.getGroup(group.id, Opts.opts(FillOpts.Acls).add(FilterOptType.Application, app2.id), superPerson)
    then:
      groupUpdated.environmentRoles.size() == 2
      groupApp2.environmentRoles.size() == 1
      groupApp2.environmentRoles[0].roles.containsAll([RoleType.READ, RoleType.CHANGE_VALUE])
  }

  def "i create a group and the user in it, the portfolio admin, and the superuser can get its details"() {
    given: "i create a normal user"
      def bobToken = personApi.create('plain-bob@mailinator.com', "William", superuser)
      def bob = personApi.getByToken(bobToken.token, Opts.empty())
    and: "i create a portfolio admin user"
      def janeToken = personApi.create('plain-jane@mailinator.com', 'Jane', superuser)
      def jane = personApi.getByToken(janeToken.token, Opts.empty())
    and: "i create a new group in the common portfolio"
      Group g = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name("plain-bob-group"), superPerson)
    and: "i update it with the basic user"
      groupSqlApi.addPersonsToGroup(g.id, [bob.id.id], superuser,Opts.empty())
    when: "i add jane as a portfolio admin"
      def latestGroup = groupSqlApi.getGroup(portfolioAdminGroup.id, Opts.opts(FillOpts.Members), superPerson)
      groupSqlApi.addPersonsToGroup(g.id, [jane.id.id], superuser,Opts.empty())
    then: "bob can get the group"
      groupSqlApi.getGroup(g.id, Opts.opts(FillOpts.Members), bob)
    and: "jane can get the group"
      groupSqlApi.getGroup(g.id, Opts.opts(FillOpts.Members), jane)
    and: "irina/superuser can get the group"
      groupSqlApi.getGroup(g.id, Opts.opts(FillOpts.Members), superPerson)
  }

  def "i can create an admin group for a portfolio and can't create another"() {
    given: "i have a portfolio"
      Portfolio p = portfolioApi.createPortfolio(new CreatePortfolio().name("Main App"), Opts.empty(), superuser)
    when: "i create an admin group for it"
      Group g = groupSqlApi.createGroup(p.id, new CreateGroup().name("admin-group").admin(true), superPerson)
    and: "i create another admin group for it"
      Group second = groupSqlApi.createGroup(p.id, new CreateGroup().name("second").admin(true), superPerson)
    and: "i look for it"
      Group pAdminGroup = groupSqlApi.findPortfolioAdminGroup(p.id, Opts.opts(FillOpts.Members))
    then: "the first admin group exists"
      g.id != null
      g.name != null
      groupSqlApi.getGroup(g.id, Opts.empty(), superPerson).name == g.name
    and: "the second one never got created"
      second == null
    and: "it was able to find the admin group from the portfolio"
      pAdminGroup != null
      pAdminGroup.name == 'admin-group'
  }

  def "i can create more than one non-admin group for a portfolio"() {
    given: "i have a portfolio"
      Portfolio p = portfolioApi.createPortfolio(new CreatePortfolio().name("Main App1"), Opts.empty(), superuser)
    when: "i create a group for it"
      Group g = groupSqlApi.createGroup(p.id, new CreateGroup().name("non-admin-group"), superPerson)
    and: "i create another group for it"
      Group second = groupSqlApi.createGroup(p.id, new CreateGroup().name("second-non-admin"), superPerson)
    then: "the first group exists"
      g.id != null
      g.name != null
      groupSqlApi.getGroup(g.id, Opts.empty(), superPerson).name == g.name
    and: "the second one exists"
      second != null
      second.id != null
      groupSqlApi.getGroup(second.id, Opts.empty(), superPerson).name == second.name
  }

  def "i can't create a group for a non-existent portfolio"() {
    when: "i create a group for a fantasy portfolio"
      Group g = groupSqlApi.createGroup(UUID.randomUUID(), new CreateGroup().name("non-admin-group"), superPerson)
    then:  "no group is created"
      g == null
  }

  def "i can't create a group for a non-existent organization"() {
    when: "i try and create a group for a non existent organization"
      Group g = groupSqlApi.createOrgAdminGroup(UUID.randomUUID(), "whatever", superPerson)
    then:
      g == null
  }

  def "i can't create a group for an organization where a group already exists (1 only)"() {
    when: "try and create another group for admin"
      Group g = groupSqlApi.createOrgAdminGroup(org.id, "whatever", superPerson)
    then:
      g == null
  }

  def "i can only add users to a group that exists"() {
    when:
      Group g = groupSqlApi.addPersonsToGroup(UUID.randomUUID(), [superuser], superuser,Opts.empty())
    then:
      g == null
  }

  static int counter = 5;

  private Group nonAdminGroup() {
    Portfolio p = portfolioApi.createPortfolio(new CreatePortfolio().name("Main App$counter"), Opts.empty(), superuser)
    Group g = groupSqlApi.createGroup(p.id, new CreateGroup().name("non-admin-group$counter"), superPerson)
    counter ++
    return g
  }

  def "i can't add non existent people to a group"() {
    given: "i have a group"
      Group g = nonAdminGroup()
      def randomUser = UUID.randomUUID()
    when: "i add a non existent person"
      Group ng = groupSqlApi.addPersonsToGroup(g.id, [randomUser], superuser,Opts.opts(FillOpts.Members))
    then:
      ng.members.find(p -> p.id.id == randomUser) == null
  }

  def "i can't create the same portfolio group name twice"() {
    given: "i have a group called ecks"
      groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name("ecks"), superPerson)
    when: "i try and create another group with the same name"
      groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name("ecks"), superPerson)
    then: "it throws a DuplicateGroupException"
      thrown(GroupApi.DuplicateGroupException)
  }

  def "i can't update to the same portfolio group name twice"() {
    given: "i have a group called ecks"
      groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name("update-ecks"), superPerson)
    when: "i try and create another group with the same name"
      def g = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name("update-ecks1"), superPerson)
      groupSqlApi.updateGroup(g.id, new UpdateGroup().version(g.version).name("update-ecks"), null, false, false, superuser, Opts.empty())
    then: "it throws a DuplicateGroupException"
      thrown(GroupApi.DuplicateGroupException)
  }


  def "i cannot add the same person to the same group twice"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    and: "i have a person"
      def person = new DbPerson(name: 'bob', email: 'bob-double-group@fred.com')
      database.save(person)
      def personId = person.id
    when: "i add a person to the group"
      Group ng = groupSqlApi.addPersonsToGroup(g.id, [personId], superuser,Opts.empty())
    and: "i add the person to the group again"
      Group sng = groupSqlApi.addPersonsToGroup(g.id, [personId], superuser,Opts.opts(FillOpts.Members))
    and: "i check the org admin groups this generic person is part of"
      def adminGroups = groupSqlApi.groupsPersonOrgAdminOf(personId)
    then:
      ng != null
      sng.members.count({m -> m.id.id == personId}) == 1
      adminGroups.isEmpty()
  }

  def "i can add three people to the same group"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    and: "i have a person"
      List<DbPerson> people = []
      (1..3).each { it ->
        def person = new DbPerson(name: 'bob', email: "bob-same-${it}@fred.com")
        database.save(person)
        people.add(person)
      }
    when: "i add all people to the group"
      Group group
      people.each { DbPerson p ->
        group = groupSqlApi.addPersonsToGroup(g.id, [p.id], superuser,Opts.opts(FillOpts.Members))
      }
    then:
      group != null
      group.members.size() == 3
  }

  def "i cannot find non-existent portfolio's admin group"() {
    when: "i try and find the admin group of a non existent portfolio"
      Group admin = groupSqlApi.findPortfolioAdminGroup(UUID.randomUUID(), Opts.empty())
    then:
      admin == null
  }

//  def "i cannot find a non-existent organization admin group"() {
//    when:
//      Group admin = groupSqlApi.findOrganizationAdminGroup(UUID.randomUUID(), Opts.opts(FillOpts.Members))
//    then:
//      admin == null
//  }

  def "i can find the admin group of the org"() {
    when:
      Group admin = groupSqlApi.findOrganizationAdminGroup(org.getId(), Opts.opts(FillOpts.Members))
    then:
      admin != null
  }

  def "i can create, add people to it, remove them and finally delete the group"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    and: "i have a person"
      def person = new DbPerson(name: 'bob', email: 'bob-create-delete@fred.com')
      database.save(person)
    and: "i am not a member of the portfolio"
      boolean amNotMember = !groupSqlApi.isPersonMemberOfPortfolioGroup(g.portfolioId, person.id)
    when: "i add a person to the group"
      Group addedToGroup = groupSqlApi.addPersonsToGroup(g.id, [person.id], superuser,Opts.opts(FillOpts.Members))
    and: "i am confirmed to be a portfolio member"
      boolean amMember = groupSqlApi.isPersonMemberOfPortfolioGroup(g.portfolioId, person.id)
    and: "i delete the person from the group"
      Group deletedFromGroup = groupSqlApi.deletePersonFromGroup(g.id, person.id, Opts.opts(FillOpts.Members))
    and: "i delete the whole group"
      groupSqlApi.deleteGroup(g.id)
    and: "i try and find the group"
      Group finding = groupSqlApi.getGroup(g.id, Opts.empty(), superPerson)
    and: "am not a portfolio member again"
      boolean amNotMemberAgain = !groupSqlApi.isPersonMemberOfPortfolioGroup(g.portfolioId, person.id)
    then:
      addedToGroup.members.size() == 1
      deletedFromGroup.members.size() == 0
      finding == null
      amNotMember
      amMember
      amNotMemberAgain
  }

  def "i cannot delete someone who isn't in a group"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    and: "i have a person"
      def person = new DbPerson(name: 'bob', email: 'bob-not-in-group@fred.com')
      database.save(person)
    when: "i try and delete them from the group"
      Group deletedFromGroup = groupSqlApi.deletePersonFromGroup(g.id, person.id, Opts.opts(FillOpts.Members))
    then:
      deletedFromGroup == null
  }

  def "i cannot delete a non-existent person from a group (no blowing up)"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    when:
      Group deletedFromGroup = groupSqlApi.deletePersonFromGroup(g.id, UUID.randomUUID(), Opts.opts(FillOpts.Members))
    then:
      deletedFromGroup == null
  }

  def "i rename a group"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    when: "i rename it"
      groupSqlApi.updateGroup(g.id, new UpdateGroup().version(g.version).name("new name"), null, false, false, superuser, Opts.empty())
    and: "find it again"
      Group ng = groupSqlApi.getGroup(g.id, Opts.empty(), superPerson)
    then:
      ng.name == "new name"
  }

  def "using the v1 API i add a couple of people, then remove one and then add a new one to the group"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    and: "some people"
      DbPerson p1 = new DbPerson.Builder().name("Sasha").email("sasha@").build()
      DbPerson p2 = new DbPerson.Builder().name("Alena").email("alena@").build()
      DbPerson p3 = new DbPerson.Builder().name("Toya").email("toya@").build()
      database.save(p1)
      database.save(p2)
      database.save(p3)
      when: "i update the group to add Sasha and Alena"
      g.members = [
        new Person().id(new PersonId().id(p1.id)),
        new Person().id(new PersonId().id(p2.id)),
      ]
      def g2 = groupSqlApi.updateGroupV1(g.id, g, null, true, true, true, superuser, new Opts().add(FillOpts.Members))
    and: "I updated the group to remove Alena and add Toya"
      def g2_copy = g2.copy()
      g2_copy.members = [
        new Person().id(new PersonId().id(p1.id)),
        new Person().id(new PersonId().id(p3.id)),
      ]
      groupSqlApi.updateGroupV1(g.id, g2_copy, null, true, true, true, superuser, new Opts().add(FillOpts.Members))
      def g3 = groupSqlApi.getGroup(g.id, new Opts().add(FillOpts.Members), superPerson)
    then:
      g2.members.size() == 2
      g2.members*.name.contains('Alena')
      g2.members*.name.contains('Sasha')
      g3.members.size() == 2
      g3.members*.name.contains('Sasha')
      g3.members*.name.contains('Toya')
  }

  def "i add a couple of people, then remove one and then add a new one to the group"() {
    given: "i have a group"
      Group g = nonAdminGroup()
    and: "some people"
      DbPerson p1 = createPerson("Jan")
//      DbPerson p1 = new DbPerson.Builder().name("Jan").email("jan@").build()
      DbPerson p2 = createPerson("Jingjing")
      DbPerson p3 = createPerson("Nine")
    when: "i update the group to add Jan and Jingjing"
      def g2 = groupSqlApi.addPersonsToGroup(g.id, [p1.id, p2.id], superuser, Opts.opts(FillOpts.Members))
    and: "I updated the group to remove Jingjing and add Nine"
      groupSqlApi.deletePersonFromGroup(g.id, p2.id, Opts.empty())
      def g3 = groupSqlApi.addPersonsToGroup(g.id, [p3.id], superuser,Opts.opts(FillOpts.Members))
    then:
      g2.members.size() == 2
      g2.members*.name.contains('Jan')
      g2.members*.name.contains('Jingjing')
      g3.members.size() == 2
      g3.members*.name.contains('Jan')
      g3.members*.name.contains('Nine')
  }

  def "i cannot rename a non-existent group"() {
    when: "i rename it"
      Group g = groupSqlApi.updateGroup(UUID.randomUUID(), new UpdateGroup().version(1).name("new name"), null,
        true, true, superuser, Opts.empty())
    then:
      g == null
  }

  def "i create several groups for a portfolio, and then look for them and they can be found in a search"() {
    given: "i have two portfolios"
      Portfolio p1 = portfolioApi.createPortfolio(new CreatePortfolio().name("Main App0"), Opts.empty(), superuser)
      Portfolio p2 = portfolioApi.createPortfolio(new CreatePortfolio().name("Second App"), Opts.empty(), superuser)
    and: "i have three groups under each with the same names"
      List<Group> p1Groups = []
      List<Group> p2Groups = []
      (1..3).each { it ->
        p1Groups.add groupSqlApi.createGroup(p1.id, new CreateGroup().name("group ${it}"), superPerson)
        p2Groups.add groupSqlApi.createGroup(p2.id, new CreateGroup().name("group ${it}"), superPerson)
      }
    when: "i search for groups under p1"
      List<Group> groupsP1 = groupSqlApi.findGroups(p1.getId(), null, SortOrder.ASC, Opts.empty())
    and: "just search for 2 in portfolio 1"
      List<Group> groupsP1Just2 = groupSqlApi.findGroups(p1.getId(), '2', SortOrder.ASC, Opts.empty())
    and: "i reverse sort for groups under p2"
      List<Group> groupsP2 = groupSqlApi.findGroups(p2.getId(), null, SortOrder.DESC, Opts.empty())
    and: "just search for 3 in portfolio 2"
      List<Group> groupsP2Just3 = groupSqlApi.findGroups(p2.getId(), '3', SortOrder.DESC, Opts.empty())
    then:
      groupsP1.size() == 3
      groupsP1Just2.size() == 1
      groupsP1*.name == ['group 1', 'group 2', 'group 3']
      groupsP1Just2*.name == ['group 2']
    and:
      groupsP2.size() == 3
      groupsP2Just3.size() == 1
      groupsP2*.name == ['group 3', 'group 2', 'group 1']
      groupsP2Just3*.name == ['group 3']
  }

  def "groups come with how many active members they have, when it is asked for"() {
    given: "two portfolios, with a group that has nobody in it, and one of two people and a service account"
      def bakery = portfolioApi.createPortfolio(new CreatePortfolio().name("kwong pastry counts").description("x"), Opts.empty(), superuser)
      def other = portfolioApi.createPortfolio(new CreatePortfolio().name("omu&co counts").description("x"), Opts.empty(), superuser)
      def bakers = groupSqlApi.createGroup(bakery.id, new CreateGroup().name("bakers"), superPerson)
      groupSqlApi.createGroup(bakery.id, new CreateGroup().name("nobody yet"), superPerson)
      def elsewhere = groupSqlApi.createGroup(other.id, new CreateGroup().name("bakers"), superPerson)
      def ling = member("ling-counts"), orm = member("orm-counts"), juad = member("juad-counts", PersonType.SERVICEACCOUNT)
      groupSqlApi.addPersonsToGroup(bakers.id, [ling.id, orm.id, juad.id], superuser, Opts.empty())
      groupSqlApi.addPersonsToGroup(elsewhere.id, [ling.id], superuser, Opts.empty())
      def counts = { UUID id, String filter = null ->
        groupSqlApi.findGroups(id, filter, SortOrder.ASC, Opts.opts(FillOpts.CountMembers))
          .findAll { !it.admin }.collectEntries { [it.name, it.memberCount] }
      }
    expect:
      counts(bakery.id) == ['bakers': 3, 'nobody yet': 0]
      counts(bakery.id, 'baker') == ['bakers': 3]
      counts(other.id) == ['bakers': 1]
      groupSqlApi.findGroups(bakery.id, null, SortOrder.ASC, Opts.empty())*.memberCount.every { it == null }
    and: "it is as many as the group has when it is read on its own"
      groupSqlApi.getGroup(bakers.id, Opts.opts(FillOpts.MembersV2), superPerson).simpleMembers.size() == 3
    when: "one is deactivated but still in the group"
      orm.whenArchived = LocalDateTime.now()
      database.save(orm)
    then:
      counts(bakery.id) == ['bakers': 2, 'nobody yet': 0]
      groupSqlApi.getGroup(bakers.id, Opts.opts(FillOpts.MembersV2), superPerson).simpleMembers.size() == 2
  }

  private DbPerson member(String name, PersonType type = PersonType.PERSON) {
    def person = new DbPerson.Builder().email("${name}@kwongpastry.example").name(name).personType(type).build()
    database.save(person)
    return person
  }

  def "I create four groups of which two are admin and add a person to one admin and one non admin group and they should have 1 admin group"() {
    given: "I have a portfolio"
      Portfolio pi = portfolioApi.createPortfolio(new CreatePortfolio().name("access test"), Opts.empty(), superuser)
    and: "I create four groups"
      def g1 = groupSqlApi.createGroup(pi.id, new CreateGroup().name("g1-access").admin(true), superPerson)
      def g2 = groupSqlApi.createGroup(pi.id, new CreateGroup().name("g2-access").admin(true), superPerson)
      def g3 = groupSqlApi.createGroup(pi.id, new CreateGroup().name("g3-access"), superPerson)
      def g4 = groupSqlApi.createGroup(pi.id, new CreateGroup().name("g4-access"), superPerson)
    and: "i add a person to this group"
      DbPerson user = new DbPerson.Builder().email("bob-test@featurehub.io").name("Rob test").build();
      database.save(user);
      groupSqlApi.addPersonsToGroup(g1.id, [user.id], superuser,Opts.empty())
      groupSqlApi.addPersonsToGroup(g3.id, [user.id], superuser,Opts.empty())
    when: "i get their admin groups"
      List<Group> groups = groupSqlApi.groupsWherePersonIsAnAdminMember(user.id)
    then:
      groups.size() == 1
      groups[0].name == 'g1-access'
  }

  def "I wish to update a group with environment acls"() {
    given: "I have a portfolio"
      Portfolio pi = portfolioApi.createPortfolio(new CreatePortfolio().name("acl test1"), Opts.empty(), superuser)
    and: "I create a group"
      def g1 = groupSqlApi.createGroup(pi.id, new CreateGroup().name("g1-access-acl1").admin(false), superPerson)
    and: "an application"
      def portfo = database.find(DbPortfolio, pi.id)
      def app = new DbApplication.Builder().name("g1-name-acl").portfolio(portfo).whoCreated(user).build()
      database.save(app)
    and: "an environment"
      DbEnvironment env = new DbEnvironment.Builder().name("gp-acl-1").parentApplication(app).whoCreated(user).build()
      database.save(env)
    and: "another environment"
      DbEnvironment env2 = new DbEnvironment.Builder().name("gp-acl-2").parentApplication(app).whoCreated(user).build()
      database.save(env2)
    and: "i add a third environment that i wont actually add roles for but ensure it doesnt get added to the group ACLs"
      DbEnvironment env3 = new DbEnvironment.Builder().name("gp-acl-3").parentApplication(app).whoCreated(user).build()
      database.save(env3)
    when: "I update the group to include acls"
      def updGroup = groupSqlApi.updateGroup(g1.id, new UpdateGroup().version(g1.version).environmentRoles(
        [new EnvironmentGroupRole().environmentId(env.id).roles([RoleType.CHANGE_VALUE, RoleType.LOCK])]
      ), null, false, true, superuser, new Opts().add(FillOpts.Acls))
    and: "i get the group with acls requested"
      def getUpd = groupSqlApi.getGroup(g1.id, new Opts().add(FillOpts.Acls), superPerson)
    and: "the i update the roles"
      def updGroup1 = groupSqlApi.updateGroup(g1.id, new UpdateGroup().version(getUpd.version).environmentRoles(
      [
        new EnvironmentGroupRole().environmentId(env.id).roles([RoleType.LOCK, RoleType.READ]),
        new EnvironmentGroupRole().environmentId(env3.id)]
      ), null, false, true, superuser, new Opts().add(FillOpts.Acls))
    and: "then i add another environment role and remove the first"
      def updGroup2 = groupSqlApi.updateGroup(g1.id, new UpdateGroup().version(updGroup1.version).environmentRoles(
        [new EnvironmentGroupRole().environmentId(env2.id).roles([RoleType.UNLOCK]), // READ implicit
         new EnvironmentGroupRole().environmentId(env.id),
         new EnvironmentGroupRole().environmentId(env3.id) ]
      ), null, false, true, superuser, new Opts().add(FillOpts.Acls))
    and: "then i add back in just environment 1 but it should preserve environment 2"
      def updGroup3 = groupSqlApi.updateGroup(g1.id, new UpdateGroup().version(updGroup2.version).environmentRoles(
        [new EnvironmentGroupRole().environmentId(env.id).roles([RoleType.LOCK])] // READ implicit
      ), null, false, true, superuser, new Opts().add(FillOpts.Acls))
    and: "i get the env2 with its group roles"
      def fullEnv2 = environmentSqlApi.get(env2.id, Opts.opts(FillOpts.Acls), superPerson)
    then:
      updGroup.environmentRoles.size() == 1
      updGroup.environmentRoles[0].roles.containsAll([RoleType.CHANGE_VALUE, RoleType.LOCK])
      getUpd.environmentRoles.size() == 1
      getUpd.environmentRoles[0].roles.containsAll([RoleType.CHANGE_VALUE, RoleType.LOCK])
      updGroup1.environmentRoles.size() == 1
      updGroup1.environmentRoles[0].roles.containsAll([RoleType.READ, RoleType.LOCK])
      updGroup2.environmentRoles.size() == 1
      updGroup2.environmentRoles[0].roles.containsAll([RoleType.UNLOCK])
      updGroup3.environmentRoles.size() == 2
      updGroup3.environmentRoles.find({it.environmentId == env.id})
      updGroup3.environmentRoles.find({it.environmentId == env2.id})
      fullEnv2.groupRoles.find({it.groupId == g1.id})?.roles?.containsAll([RoleType.UNLOCK, RoleType.READ])
  }

  def "i wish to add an application acl to a group"() {
    given: "i create a group with the application acl"
      def g1 = groupSqlApi.createGroup(commonPortfolio.id,
        new CreateGroup().name("app acl group1")
          .applicationRoles([
            new ApplicationGroupRole()
              .roles([ApplicationRoleType.FEATURE_EDIT])
              .applicationId(commonApplication1.id)
          ]), superPerson)
    and: "i find the group including the acls"
      def found = groupSqlApi.getGroup(g1.id, Opts.opts(FillOpts.Acls), superPerson)
    and: "i update the group to include environment acls"
      def upd = new UpdateGroup().version(g1.version)
        .environmentRoles([
          new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE]).environmentId(env1App1.id).groupId(g1.id)
        ]).applicationRoles([
        new ApplicationGroupRole().roles([ApplicationRoleType.FEATURE_EDIT]).applicationId(commonApplication2.id),
      ])
      upd.applicationRoles.addAll(found.applicationRoles)
      def up1 = groupSqlApi.updateGroup(g1.id, upd,
         null, true, true,superuser,  Opts.opts(FillOpts.Acls))
    when: "i find the group"
      def found1 = groupSqlApi.getGroup(g1.id, Opts.opts(FillOpts.Acls), superPerson)
    then:
      found.applicationRoles.size() == 1
      found1.environmentRoles.size() == 1
      found1.applicationRoles.size() == 2
  }

  def "i have two superadmins and one can remove the other as a superadmin"() {
    given: "i have another superadmin"
      def iSuperPerson = new DbPerson.Builder().email("irushka@featurehub.io").name("Irina").build()
      database.save(iSuperPerson)
      def adminGroup = groupSqlApi.findOrganizationAdminGroup(org.id, Opts.empty())
      groupSqlApi.addPersonsToGroup(adminGroup.id, [iSuperPerson.id], superuser,Opts.empty())
    and: "i get the person"
      def person = personApi.get(iSuperPerson.id, Opts.opts(FillOpts.Groups))
    when: "i update the person to remove the superuser group"
      person.groups.removeIf(it -> it.admin && !it.portfolioId)
      def updatedPerson = personApi.update(person.id.id, person, Opts.opts(FillOpts.Groups), superPerson.id.id)
    then:
      updatedPerson.groups.find(g -> g.admin && g.portfolioId == null) == null
//      1 * internalGroupSqlApi.adminGroupsPersonBelongsTo(person.id.id) >> [internalGroupSqlApi.superuserGroup(conversions.dbOrganization())]
  }

  def "i have a user who is a group member admin"() {
    given: "i create a group with Group Member Admin portfolio roles"
      def managerGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()).addPortfolioRolesItem(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER), superPerson)
    and: "i have another group with no specific permissions"
      def plainGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()), superPerson)
    and: "I have 3 people"
      def p1 = createPerson(ranName())
      def p2 = createPerson(ranName())
      def p3 = createPerson(ranName())
    when: "I add the first and second person to the group manager group"
      def foundGroup = groupSqlApi.addPersonsToGroup(managerGroup.id, [p1.id, p2.id], superuser, Opts.opts(FillOpts.MembersV2))
    then: "the group should have these two members and a portfolio role of group member manager"
      foundGroup.simpleMembers.size() == 2
      foundGroup.simpleMembers.find({it.id == p1.id})
      foundGroup.simpleMembers.find({it.id == p2.id})
    when: "I add the second and third person to the normal group as a group manager, it should only add the non-group manager"
      foundGroup = groupSqlApi.addPersonsToGroup(plainGroup.id, [p2.id, p3.id], p1.id, Opts.opts(FillOpts.MembersV2))
    then: "the members should be just 1 person"
      foundGroup.simpleMembers.size() == 1
      foundGroup.simpleMembers.find({it.id == p3.id})
    when: "Even a superuser cannot add a group member manager to a normal group"
      foundGroup = groupSqlApi.addPersonsToGroup(plainGroup.id, [p2.id], superuser, Opts.opts(FillOpts.MembersV2))
    then: "the members should be just 1 person"
      foundGroup.simpleMembers.size() == 1
      foundGroup.simpleMembers.find({it.id == p3.id})
  }

  def "a person is a group member manager in any portfolio only while they are in a live group with that role"() {
    given:
      def managerGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()).addPortfolioRolesItem(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER), superPerson)
      def strategyGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()).addPortfolioRolesItem(PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT), superPerson)
      def manager = createPerson(ranName())
      def strategist = createPerson(ranName())
      def outsider = createPerson(ranName())
      groupSqlApi.addPersonsToGroup(managerGroup.id, [manager.id], superuser, Opts.empty())
      groupSqlApi.addPersonsToGroup(strategyGroup.id, [strategist.id], superuser, Opts.empty())
    expect:
      groupSqlApi.isGroupMemberManagerInAnyPortfolio(manager.id)
      !groupSqlApi.isGroupMemberManagerInAnyPortfolio(strategist.id)
      !groupSqlApi.isGroupMemberManagerInAnyPortfolio(outsider.id)
    when: "their group is deleted"
      groupSqlApi.deleteGroup(managerGroup.id)
    then:
      !groupSqlApi.isGroupMemberManagerInAnyPortfolio(manager.id)
  }

  def "groups with ACLs cannot be changed to have group member manager roles"() {
    given: "i have another group with no specific permissions"
      def plainGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()), superPerson)
    when: "i set the READ ACL for all members of this group for the common application"
      def appDetails = applicationSqlApi.getApplication(commonApplication1.id, Opts.opts(FillOpts.Environments))
    then: "there is at least one environment"
      appDetails.environments.size() > 0
    when: "i update the group to add permissions for all known environments"
      def permGroup = groupSqlApi.updateGroup(plainGroup.id, new UpdateGroup().version(plainGroup.version)
        .environmentRoles(appDetails.environments.collect( { new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE]).environmentId(it.id).groupId(plainGroup.id)})),
        commonApplication1.id, false, true, superuser, Opts.opts(FillOpts.Acls))
    then: "the new group has environment roles"
      permGroup.environmentRoles.size() == appDetails.environments.size()
      permGroup.portfolioRoles.isEmpty()
    when: "i try and update the group to add the portfolio role for a group member manager"
      def updatedGroup = groupSqlApi.updateGroup(plainGroup.id,
        new UpdateGroup().version(permGroup.version).portfolioRoles([PortfolioGroupRoleType.GROUP_MEMBER_MANAGER, PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT] as Set),
        commonApplication1.id, false, false, superuser, Opts.empty())
    then: "the updated group still has no portfolio roles as they are ignored"
      thrown(GroupApi.CannotSetGroupManagerRoleOnAclGroup)
    when: "i create a group and then try and assign it a GMM role and ACL roles at the same time, the ACL roles do not get applied"
      def gmmGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()), superPerson)
      def gmmUpdatedGroup = groupSqlApi.updateGroup(gmmGroup.id, new UpdateGroup().version(gmmGroup.version)
        .portfolioRoles([PortfolioGroupRoleType.GROUP_MEMBER_MANAGER,] as Set)
        .environmentRoles(appDetails.environments.collect( { new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE]).environmentId(it.id).groupId(plainGroup.id)})),
        commonApplication1.id, false, true, superuser, Opts.opts(FillOpts.Acls))
    then:
      gmmUpdatedGroup.portfolioRoles.size() == 1
      gmmUpdatedGroup.environmentRoles.size() == 0
  }

  def "a group with a group manager portfolio role cannot add other portfolio roles"() {
    given: "we have a group for member managers"
      def gmmGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()).portfolioRoles([PortfolioGroupRoleType.GROUP_MEMBER_MANAGER,] as Set), superPerson)
    when: "i update the group to add another role"
      gmmGroup = groupSqlApi.updateGroup(gmmGroup.id,
          new UpdateGroup().version(gmmGroup.version).portfolioRoles([PortfolioGroupRoleType.GROUP_MEMBER_MANAGER, PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT] as Set),
        null, false, false, superuser, Opts.empty())
    then:
      thrown(GroupApi.CannotCombineGroupManagerRole)
    when: "i remove the GMM role, I should be able to replace it"
      gmmGroup = groupSqlApi.updateGroup(gmmGroup.id,
        new UpdateGroup().version(gmmGroup.version).portfolioRoles([PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT] as Set),
        null, false, false, superuser, Opts.empty())
    then:
      gmmGroup.portfolioRoles.size() == 1
      gmmGroup.portfolioRoles.contains(PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT)
  }

  def "a member of a group with an ACL cannot be added to a group-member-manager group"() {
    given: "we have a group for member managers"
      def gmmGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()).portfolioRoles([PortfolioGroupRoleType.GROUP_MEMBER_MANAGER,] as Set), superPerson)
    and: "a group that will have ACLs"
      def aclGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()), superPerson)
      aclGroup = groupSqlApi.updateGroup(aclGroup.id, new UpdateGroup().version(aclGroup.version).environmentRoles([
        new EnvironmentGroupRole().roles([RoleType.CHANGE_VALUE]).environmentId(env1App1.id).groupId(aclGroup.id)
      ]), commonApplication1.id, false, true, superuser, Opts.opts(FillOpts.Acls))
    and: "i make a second group with no ACLs but isn't a GMM group"
      def userGroup = groupSqlApi.createGroup(commonPortfolio.id, new CreateGroup().name(ranName()), superPerson)
    and: "a member manager person"
      def gmmPerson = createPerson()
    and: "a ACL person"
      def aclPerson = createPerson()
    when: "we add the users to the appropriate groups"
      def gmmMembers = groupSqlApi.addPersonsToGroup(gmmGroup.id, [gmmPerson.id], superuser, Opts.opts(FillOpts.MembersV2))
      def aclMembers = groupSqlApi.addPersonsToGroup(aclGroup.id, [aclPerson.id], gmmPerson.id, Opts.opts(FillOpts.MembersV2))
    then: "groups should have one member each"
      gmmMembers.simpleMembers.size() == 1
      aclMembers.simpleMembers.size() == 1
    when: "i ask the GMM user to add themselves to the user group they should not be able to"
      def userGroupMembers = groupSqlApi.addPersonsToGroup(userGroup.id, [gmmPerson.id], gmmPerson.id, Opts.opts(FillOpts.MembersV2))
    then:
      userGroupMembers.simpleMembers.size() == 0
    when: "i ask gmm user to add themselves to the acl group they cannot"
      aclMembers = groupSqlApi.addPersonsToGroup(aclGroup.id, [gmmPerson.id], gmmPerson.id, Opts.opts(FillOpts.MembersV2))
    then:
      aclMembers.simpleMembers.size() == 1
      aclMembers.simpleMembers.find({it.id == gmmPerson.id}) == null
    when: "i try and add the acl user to the gmm user group i cannot"
      gmmMembers = groupSqlApi.addPersonsToGroup(gmmGroup.id, [aclPerson.id], gmmPerson.id, Opts.opts(FillOpts.MembersV2))
    then:
      gmmMembers.simpleMembers.size() == 1
    when: "the super user tries to add the acl user to the gmm, they also cannot"
      gmmMembers = groupSqlApi.addPersonsToGroup(gmmGroup.id, [aclPerson.id], superuser, Opts.opts(FillOpts.MembersV2))
    then:
      gmmMembers.simpleMembers.size() == 1
    when: "the GMM user tries to add a GMM user to the portfolio admin group, they cannot"
      def gmm2Person = createPerson()
      gmmMembers = groupSqlApi.addPersonsToGroup(gmmGroup.id, [gmm2Person.id], gmmPerson.id, Opts.opts(FillOpts.MembersV2))
      def portfolioGroup = groupSqlApi.getGroup(groupSqlApi.getPortfolioAdminGroup(commonPortfolio.id), Opts.empty(), superuser)
      portfolioGroup = groupSqlApi.addPersonsToGroup(portfolioGroup.id, [gmm2Person.id], gmmPerson.id, Opts.opts(FillOpts.MembersV2))
    then:
      portfolioGroup.simpleMembers.find({it.id == gmm2Person.id}) == null
    when: "a GMM tries to add a normal person to the portfolio admin group, they can"
      portfolioGroup = groupSqlApi.addPersonsToGroup(portfolioGroup.id, [aclPerson.id], gmmPerson.id, Opts.opts(FillOpts.MembersV2))
    then:
      portfolioGroup.simpleMembers.find({it.id == aclPerson.id})
    and:
      groupSqlApi.groupsCurrentUserCanAddUsersTo(aclPerson.id, [aclGroup.id]) == [aclGroup.id]
    when: "i ask for the groups a superuser can add"
      def groupIds = [aclGroup.id, gmmGroup.id, userGroup.id, adminGroup.id]
    then: "all of them should be returned"
      groupSqlApi.groupsCurrentUserCanAddUsersTo(superuser, groupIds).intersect(groupIds).size() == groupIds.size()
  }
}
