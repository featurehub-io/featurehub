package io.featurehub.db.services

import io.featurehub.db.api.ScimGroupPatch
import groovy.transform.CompileStatic
import io.ebean.test.LoggedSql
import io.featurehub.db.api.GroupApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.api.ScimAttribute
import io.featurehub.db.api.ScimGroupApi
import io.featurehub.db.api.ScimMemberChanges
import io.featurehub.db.api.ScimPersonChange
import io.featurehub.db.api.ScimQuery
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.DbDirectoryGroupMember
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScimGroupMapping
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbDirectoryGroup
import io.featurehub.db.model.query.QDbDirectoryGroupMember
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbScimGroupMapping
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.UpdateGroup
import io.featurehub.mr.model.UpdatePerson
import io.featurehub.mr.model.UpdatedSystemConfig
import io.featurehub.systemcfg.ScimConfig
import spock.lang.Unroll

class ScimGroupSpec extends Base2Spec {
  ScimTokenSqlApi tokens
  ScimUserSqlApi users
  ScimGroupSqlApi groups
  PersonSqlApi personSqlApi
  PortfolioSqlApi portfolioSqlApi
  Portfolio portfolio
  Group bakers
  Group tasters
  DbGroup portfolioAdmin
  DbGroup superuserGroup

  def setup() {
    tokens = new ScimTokenSqlApi(convertUtils)
    users = new ScimUserSqlApi(convertUtils, tokens, archiveStrategy)
    groups = new ScimGroupSqlApi(convertUtils, groupSqlApi)
    personSqlApi = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi, new PersonalAccessTokenSqlApi(convertUtils))
    portfolioSqlApi = new PortfolioSqlApi(db, convertUtils, archiveStrategy)
    portfolio = portfolioSqlApi.createPortfolio(new CreatePortfolio().name("kwong pastry ${ranName()}"), Opts.empty(), superuser)
    bakers = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name('bakers'), superPerson)
    tasters = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name('tasters'), superPerson)
    portfolioAdmin = adminGroupOf(portfolio.id) ?: dbGroup(groupSqlApi.createGroup(portfolio.id,
      new CreateGroup().name('pastry admins').admin(true), superPerson).id)
    superuserGroup = superuserGroup(org.id)
    setSwitches(false, false)
  }

  @CompileStatic
  static DbGroup adminGroupOf(UUID portfolioId) {
    return new QDbGroup().owningPortfolio.id.eq(portfolioId).adminGroup.isTrue().whenArchived.isNull().findOne()
  }

  @CompileStatic
  static DbGroup superuserGroup(UUID orgId) {
    return new QDbGroup().owningOrganization.id.eq(orgId).owningPortfolio.isNull().adminGroup.isTrue().findOne()
  }

  @CompileStatic
  static io.featurehub.db.model.DbDirectoryGroup directoryGroup(UUID id) {
    return new QDbDirectoryGroup().id.eq(id).findOne()
  }

  @CompileStatic
  static DbGroup dbGroup(UUID id) {
    return new QDbGroup().id.eq(id).findOne()
  }

  @CompileStatic
  static DbGroupMember link(UUID personId, UUID groupId) {
    // not from this transaction's cache: some changes are made in transactions of their own
    return new QDbGroupMember().person.id.eq(personId).group.id.eq(groupId)
      .setPersistenceContextScope(io.ebean.PersistenceContextScope.QUERY).findOne()
  }

  @CompileStatic
  static void removeSetting(UUID orgId, String key) {
    new QDbSystemConfig().id.orgId.eq(orgId).id.key.eq(key).delete()
  }

  @CompileStatic
  static void dropMappingsNeedingSwitches() {
    new QDbScimGroupMapping().group.adminGroup.isTrue().delete()
  }

  void setSwitches(boolean superuserOn, boolean portfolioAdminOn) {
    dropMappingsNeedingSwitches()
    [(ScimConfig.cfg_allow_superuser): superuserOn, (ScimConfig.cfg_allow_portfolio_admin): portfolioAdminOn].each { key, on ->
      removeSetting(org.id, key)
      def cfg = new DbSystemConfig(key, org.id, dbSuperPerson)
      cfg.value = on.toString()
      db.save(cfg)
    }
  }

  UUID person(String who = 'ling') {
    return users.create(new ScimPersonChange("${who}-${ranName().toLowerCase()}@omuandco.example", who, null, true)).id
  }

  boolean inGroup(UUID personId, UUID groupId) {
    return link(personId, groupId) != null
  }

  /** read with SQL, not through a bean: some changes are made in transactions of their own */
  boolean manual(UUID personId, UUID groupId) {
    def row = db.sqlQuery('select manual from fh_person_group_link where fk_person_id = ? and fk_group_id = ?')
      .setParameters(personId, groupId).findOne()
    assert row != null
    return row.getBoolean('manual')
  }

  // ---- directory groups through SCIM

  def "a directory group is created with its members, and found by displayName or externalId"() {
    given:
      def ling = person('ling')
      def orm = person('orm')
      def external = "entra-${ranName()}"
    when:
      def created = groups.create('  Kwong Pastry Bakers  ', external, [ling, orm] as Set)
    then:
      created.displayName == 'Kwong Pastry Bakers'
      created.members*.id as Set == [ling, orm] as Set
      groups.get(created.id, false).members == null
      groups.find(new ScimQuery.Eq(ScimAttribute.DISPLAY_NAME, 'kwong pastry bakers'), 1, 10, false).groups*.id.contains(created.id)
      groups.find(new ScimQuery.Eq(ScimAttribute.EXTERNAL_ID, external), 1, 10, true).groups*.id == [created.id]
    and: "it gives no one anything until it is mapped"
      !inGroup(ling, bakers.id)
  }

  def "members must be people SCIM manages, and an externalId belongs to one group"() {
    given:
      def external = "okta-${ranName()}"
      groups.create('tofu', external, [] as Set)
      def sa = new DbPerson.Builder().email("${UUID.randomUUID()}@admin.sa.featurehub.io").name('robot')
        .personType(PersonType.SERVICEACCOUNT).build()
      db.save(sa)
    when:
      groups.create('uni', null, [sa.id, UUID.randomUUID()] as Set)
    then:
      def e = thrown(ScimGroupApi.UnknownMemberException)
      e.ids.size() == 2
    when:
      groups.create('juad', external, [] as Set)
    then:
      thrown(ScimGroupApi.ConflictException)
  }

  def "the people a group may have can be narrowed, and both a create and a change are checked against them"() {
    given: "only orm may be a member"
      def orm = person('orm')
      def ling = person('ling')
      def narrowed = new ScimGroupSqlApi(convertUtils, groupSqlApi) {
        @Override
        protected Set<UUID> knownMembers(Set<UUID> ids) { return ids.findAll { it == orm } as Set }
      }
    when:
      narrowed.create('omu&co', null, [orm, ling] as Set)
    then:
      def e = thrown(ScimGroupApi.UnknownMemberException)
      e.ids == [ling] as Set
    when:
      def made = narrowed.create('omu&co', null, [orm] as Set)
      narrowed.patch(made.id, 'omu&co', null, new ScimMemberChanges(null, [ling] as Set, [] as Set), null)
    then:
      thrown(ScimGroupApi.UnknownMemberException)
  }

  def "a change to the members alone changes the version, and an old version is refused"() {
    given:
      def group = groups.create('chago', null, [] as Set)
      def ling = person()
    when:
      def changed = groups.patch(group.id, 'chago', null, new ScimMemberChanges(null, [ling] as Set, [] as Set), group.version)
    then:
      changed.version > group.version
    when:
      groups.patch(group.id, 'chago', null, new ScimMemberChanges(), group.version)
    then:
      thrown(ScimGroupApi.VersionMismatchException)
  }

  def "a PATCH changes only what it names, from the group as it is when the change is made"() {
    given:
      def group = groups.create('isaan', "entra-isaan-${ranName()}".toString(), [] as Set)
      // renamed after a members-only PATCH read the group
      groups.patch(group.id, new ScimGroupPatch('isaan bakers', null, false, new ScimMemberChanges()), null)
    when: "that PATCH, which named no version, is made"
      def changed = groups.patch(group.id,
        new ScimGroupPatch(null, null, false, new ScimMemberChanges(null, [person()] as Set, [] as Set)), null)
    then:
      changed.displayName == 'isaan bakers'
      changed.externalId == group.externalId
      changed.members.size() == 1
  }

  def "two groups created at once can't take the same externalId"() {
    given: "what setup made is committed, so the other thread sees it"
      db.currentTransaction()?.commitAndContinue()
      def external = "entra-${ranName()}".toString()
    when: "this transaction takes the externalId, and the other tries before it is committed"
      groups.create('morning bakers', external, [] as Set)
      def other = raceWith { groups.create('evening bakers', external, [] as Set) }
    then: "it waited for this one, then found the externalId taken"
      other.waited
      other.value == null
      other.error instanceof ScimGroupApi.ConflictException
  }

  // ---- mappings and the memberships they give

  def "a mapping to a group archived since stays known: sent back it is kept or dropped as asked, and isn't shown"() {
    given:
      def gone = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("gone ${ranName()}"), superPerson)
      def directory = groups.create('juad', null, [person()] as Set)
      groups.setMappings(directory.id, [gone.id] as Set, superuser, null)
      groupSqlApi.deleteGroup(gone.id)
    when: "the current mappings plus one, as the admin app sends them"
      def kept = groups.setMappings(directory.id, [gone.id, tasters.id] as Set, superuser, null)
    then:
      kept.mappedGroups*.groupId == [tasters.id]
    when:
      def dropped = groups.setMappings(directory.id, [tasters.id] as Set, superuser, null)
    then:
      dropped.mappedGroups*.groupId == [tasters.id]
  }

  def "mapping a directory group puts its members in the group, as they join and leave it"() {
    given:
      def ling = person('ling')
      def orm = person('orm')
      def directory = groups.create('bakers', null, [ling] as Set)
    when:
      def mapped = groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    then:
      mapped.mappedGroups*.groupId == [bakers.id]
      mapped.mappedGroups[0].portfolioName == portfolio.name
      mapped.memberCount == 1
      inGroup(ling, bakers.id)
      !link(ling, bakers.id).manual
    when: "orm joins and ling leaves"
      groups.patch(directory.id, 'bakers', null, new ScimMemberChanges(null, [orm] as Set, [ling] as Set), null)
    then:
      inGroup(orm, bakers.id)
      !inGroup(ling, bakers.id)
    when: "the mapping goes"
      groups.removeMapping(directory.id, bakers.id, superuser)
    then:
      !inGroup(orm, bakers.id)
  }

  def "a mappings save made from an older list is refused, so a mapping someone removed meanwhile isn't put back"() {
    given: "a superuser opens the mappings of a directory group mapped to bakers and tasters"
      def ling = person('ling')
      def directory = groups.create('pastry team', null, [ling] as Set)
      def start = groups.directoryGroup(directory.id).mappingsVersion
      def seen = groups.setMappings(directory.id, [bakers.id, tasters.id] as Set, superuser, start).mappingsVersion
    and: "another superuser takes tasters away"
      def now = groups.setMappings(directory.id, [bakers.id] as Set, superuser, seen).mappingsVersion
    when: "the first one's dialog, still showing tasters, adds nothing new but saves its list"
      groups.setMappings(directory.id, [bakers.id, tasters.id] as Set, superuser, seen)
    then:
      thrown(ScimGroupApi.MappingsChangedException)
      now > seen
      seen > start
      groups.directoryGroup(directory.id).mappedGroups*.groupId == [bakers.id]
      groups.directoryGroup(directory.id).mappingsVersion == now
      !inGroup(ling, tasters.id)
      inGroup(ling, bakers.id)
  }

  def "removing one mapping changes the version too, and the identity provider's changes don't"() {
    given:
      def ling = person('ling')
      def orm = person('orm')
      def directory = groups.create('pastry team', null, [ling] as Set)
      def seen = groups.setMappings(directory.id, [bakers.id, tasters.id] as Set, superuser, null).mappingsVersion
    when: "the identity provider renames it and changes its members"
      groups.patch(directory.id, 'pastry team isaan', null, new ScimMemberChanges(null, [orm] as Set, [] as Set), null)
    then: "a save made before that still goes through"
      groups.setMappings(directory.id, [bakers.id, tasters.id] as Set, superuser, seen).mappingsVersion == seen
    when: "someone removes one mapping on its own"
      groups.removeMapping(directory.id, tasters.id, superuser)
      groups.setMappings(directory.id, [bakers.id, tasters.id] as Set, superuser, seen)
    then:
      thrown(ScimGroupApi.MappingsChangedException)
      groups.directoryGroup(directory.id).mappedGroups*.groupId == [bakers.id]
  }

  def "someone an admin added by hand stays when their directory group stops putting them there"() {
    given:
      def ling = person()
      groupSqlApi.addPersonsToGroup(bakers.id, [ling], superuser, Opts.empty())
      def directory = groups.create('bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    expect:
      link(ling, bakers.id).manual
    when:
      groups.patch(directory.id, 'bakers', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
    then:
      inGroup(ling, bakers.id)
  }

  def "adding through the API someone a directory group already put there makes it manual, and isn't refused"() {
    given:
      def ling = person()
      def directory = groups.create('bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    when: "as the REST endpoints add them, refusing a list in which no one could be added"
      groupSqlApi.addPersonsToGroupWithValidate(bakers.id, [ling], superuser, Opts.empty())
    then:
      noExceptionThrown()
      link(ling, bakers.id).manual
    when: "adding them again, when there is nothing left to do"
      groupSqlApi.addPersonsToGroupWithValidate(bakers.id, [ling], superuser, Opts.empty())
    then: "is refused as before"
      thrown(GroupApi.NoValidUsersToAddToGroup)
  }

  def "an admin adding someone a directory group already put there makes it manual too"() {
    given:
      def ling = person()
      def directory = groups.create('bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    when:
      groupSqlApi.addPersonsToGroup(bakers.id, [ling], superuser, Opts.empty())
    then:
      link(ling, bakers.id).manual
    when: "the directory group lets them go"
      groups.delete(directory.id, null)
    then:
      inGroup(ling, bakers.id)
  }

  def "removing by hand someone a directory group puts there clears only the manual part: #how"() {
    given:
      def ling = person()
      groupSqlApi.addPersonsToGroup(bakers.id, [ling], superuser, Opts.empty())
      def directory = groups.create('bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    when:
      removeByHand(how, ling)
    then: "still there, through the directory group"
      !manual(ling, bakers.id)
    when: "the directory group lets them go"
      groups.patch(directory.id, 'bakers', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
    then:
      !inGroup(ling, bakers.id)
    where:
      how << ['removing them from it', 'saving the group without them', 'saving the person without the group']
  }

  void removeByHand(String how, UUID p) {
    switch (how) {
      case 'removing them from it':
        groupSqlApi.deletePersonFromGroup(bakers.id, p, Opts.empty())
        break
      case 'saving the group without them':
        def g = groupSqlApi.getGroup(bakers.id, Opts.opts(io.featurehub.db.api.FillOpts.Members), superPerson)
        assert groupSqlApi.updateGroupV1(bakers.id, g.members(g.members.findAll { it.id.id != p }), null, true, false, false,
          superuser, Opts.empty()) != null
        break
      default:
        // the person update runs in a transaction of its own, which sees only committed data
        db.currentTransaction()?.commitAndContinue()
        def stored = convertUtils.byPerson(p)
        assert personSqlApi.updateV2(p, new UpdatePerson().version(stored.version).groups([tasters.id]), superuser) != null
    }
  }

  def "two directory groups mapped to one group: leaving one keeps the membership, leaving both ends it"() {
    given:
      def ling = person()
      def morning = groups.create('morning bakers', null, [ling] as Set)
      def evening = groups.create('evening bakers', null, [ling] as Set)
      groups.setMappings(morning.id, [bakers.id] as Set, superuser, null)
      groups.setMappings(evening.id, [bakers.id] as Set, superuser, null)
    when:
      groups.patch(morning.id, 'morning bakers', null, new ScimMemberChanges(null, [] as Set, [ling] as Set), null)
    then:
      inGroup(ling, bakers.id)
    when:
      groups.patch(evening.id, 'evening bakers', null, new ScimMemberChanges(null, [] as Set, [ling] as Set), null)
    then:
      !inGroup(ling, bakers.id)
  }

  def "deleting a person through SCIM takes them out of their directory groups, so nothing puts them back"() {
    given:
      def ling = person()
      def directory = groups.create('bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    when:
      users.delete(ling, null)
      ScimMembership.recompute([ling], org.id, groupSqlApi)
    then:
      !inGroup(ling, bakers.id)
      groups.get(directory.id, true).members.isEmpty()
  }

  /**
   * another organisation's group, with a directory group of its own mapped to it that has [personId] in it. A server
   * here has one organisation, so this is made last and removed by [removeOrganisation].
   */
  @CompileStatic
  static UUID otherOrganisationGroupWith(UUID personId, UUID createdBy) {
    def other = new DbOrganization.Builder().name("omu&co ${UUID.randomUUID()}").build()
    other.save()
    def group = new DbGroup.Builder().name('juad').owningOrganization(other)
      .whoCreated(new QDbPerson().id.eq(createdBy).findOne()).build()
    group.save()
    def directory = new io.featurehub.db.model.DbDirectoryGroup()
    directory.organization = other
    directory.displayName = 'char-siu'
    directory.save()
    new DbDirectoryGroupMember(directory, new QDbPerson().id.eq(personId).findOne()).save()
    new DbScimGroupMapping(other, directory, group, createdBy).save()
    return group.id
  }

  @CompileStatic
  static void removeOrganisationOf(UUID groupId) {
    def group = new QDbGroup().id.eq(groupId).owningOrganization.fetch().findOne()
    def orgId = group.owningOrganization.id
    new QDbScimGroupMapping().organization.id.eq(orgId).delete()
    new QDbDirectoryGroupMember().directoryGroup.organization.id.eq(orgId).delete()
    new QDbDirectoryGroup().organization.id.eq(orgId).delete()
    new QDbGroupMember().group.id.eq(groupId).delete()
    group.delete()
    new io.featurehub.db.model.query.QDbOrganization().id.eq(orgId).delete()
  }

  def "an organisation's directory groups and memberships are worked out alone: another organisation's are left as they are"() {
    given: "ling is in another organisation's directory group, which its sync hasn't applied yet"
      def ling = person()
      def directory = groups.create('bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
      def otherGroup = otherOrganisationGroupWith(ling, superuser)
    when: "this organisation's memberships are worked out again"
      ScimMembership.reapply([ling], org.id, groupSqlApi)
    then:
      inGroup(ling, bakers.id)
      link(ling, otherGroup) == null
    cleanup:
      if (otherGroup) removeOrganisationOf(otherGroup)
  }

  // ---- the switches

  def "the superuser, portfolio admin and group member manager groups can't be mapped while their switches are off"() {
    given: "a group member manager can put anyone in the portfolio's admin group, so it needs that switch too"
      def directory = groups.create('admins', null, [] as Set)
      def target = which == 'superuser' ? superuserGroup.id : which == 'portfolio admin' ? portfolioAdmin.id :
        groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("managers ${ranName()}")
          .addPortfolioRolesItem(io.featurehub.mr.model.PortfolioGroupRoleType.GROUP_MEMBER_MANAGER), superPerson).id
    when:
      groups.setMappings(directory.id, [target] as Set, superuser, null)
    then:
      def e = thrown(ScimGroupApi.MappingNotAllowedException)
      e.switch == switchName
    where:
      which                  | switchName
      'superuser'            | ScimConfig.cfg_allow_superuser
      'portfolio admin'      | ScimConfig.cfg_allow_portfolio_admin
      'group member manager' | ScimConfig.cfg_allow_portfolio_admin
  }

  def "the portfolio admin switch can't be turned off while a mapping to a group member manager group needs it"() {
    given:
      setSwitches(false, true)
      def managers = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("managers ${ranName()}")
        .addPortfolioRolesItem(io.featurehub.mr.model.PortfolioGroupRoleType.GROUP_MEMBER_MANAGER), superPerson).id
      def plain = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("bakers ${ranName()}"), superPerson).id
      def directory = groups.create('kwong pastry managers', null, [] as Set)
      def check = { new ScimConfig(Mock(org.glassfish.hk2.api.IterableProvider)).presaveUpdateCheck(
        [new UpdatedSystemConfig().key(ScimConfig.cfg_allow_portfolio_admin).value(false)], org.id) }
    when: "a mapping to an ordinary portfolio group needs no switch"
      groups.setMappings(directory.id, [plain] as Set, superuser, null)
    then:
      check() == null
    when:
      groups.setMappings(directory.id, [plain, managers] as Set, superuser, null)
    then:
      check() == 'remove the 1 mapping to portfolio admin and group member manager groups first'
  }

  def "a mapped group can only become a group member manager group while the portfolio admin switch is on"() {
    given: "a directory group mapped to an ordinary portfolio group"
      def bakers = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("bakers ${ranName()}"), superPerson)
      def directory = groups.create('kwong pastry bakers', null, [] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
      def unmapped = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("tofu ${ranName()}"), superPerson)
      // committed, as the refusal rolls back the transaction it is made in
      db.currentTransaction()?.commitAndContinue()
    when: "a portfolio admin makes it a member manager group while the switch is off"
      makeManagers(bakers.id)
    then:
      thrown(GroupApi.GroupManagerRoleNeedsScimSwitch)
      !managers(bakers.id)
    when: "a group no directory group is mapped to"
      makeManagers(unmapped.id)
    then:
      managers(unmapped.id)
    when: "the switch is on"
      setSwitches(false, true)
      makeManagers(bakers.id)
    then:
      managers(bakers.id)
  }

  // ---- changes made at the same time take turns: each test makes one change in this transaction, holding its locks,
  // starts the other in a thread of its own, then commits. The other has to wait for this one, and then sees it

  /** runs [change] in another thread while this transaction is open, then commits this one: whether it had to wait */
  Map raceWith(Closure change) {
    return LockWaits.race(db, change)
  }

  SystemConfigSqlApi configApi() {
    def scimConfig = new ScimConfig(Mock(org.glassfish.hk2.api.IterableProvider) { iterator() >> { [].iterator() } })
    def provider = Mock(org.glassfish.hk2.api.IterableProvider) { iterator() >> { [scimConfig].iterator() } }
    return new SystemConfigSqlApi(convertUtils, provider, encryptionService)
  }

  @CompileStatic
  static boolean hasMapping(UUID directoryGroupId) {
    return new QDbScimGroupMapping().directoryGroup.id.eq(directoryGroupId).exists()
  }

  @CompileStatic
  static int directoryGroupsOf(UUID personId) {
    return new QDbDirectoryGroupMember().person.id.eq(personId).findCount()
  }

  /** mappings other tests committed would be counted when a switch goes off, so these tests start without any */
  @CompileStatic
  static void dropCommittedMappings(UUID orgId) {
    new QDbScimGroupMapping().organization.id.eq(orgId).delete()
  }

  @CompileStatic
  static long switchVersion(UUID orgId, String key) {
    return new QDbSystemConfig().id.orgId.eq(orgId).id.key.eq(key)
      .setPersistenceContextScope(io.ebean.PersistenceContextScope.QUERY).findOne().version
  }

  def "an admin adding someone as their directory group lets them go waits for it, and they stay, by hand"() {
    given: "ling is in bakers only through a directory group"
      def ling = person('ling')
      def directory = groups.create('kwong pastry bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
      db.currentTransaction()?.commitAndContinue()
    when: "the directory group lets ling go here, while an admin adds ling to bakers"
      groups.patch(directory.id, 'kwong pastry bakers', null, new ScimMemberChanges(null, [] as Set, [ling] as Set), null)
      def added = raceWith { groupSqlApi.addPersonsToGroup(bakers.id, [ling], superuser, Opts.empty()) }
    then: "the admin's change waited, and then put ling in bakers by hand"
      added.error == null
      added.waited
      inGroup(ling, bakers.id)
      manual(ling, bakers.id)
  }

  def "an admin adding someone in the person editor as a directory group puts them there waits for it, and they stay, by hand"() {
    given: "orm is in a directory group, mapped to tasters only"
      def orm = person('orm')
      def directory = groups.create('omu&co bakers', null, [orm] as Set)
      groups.setMappings(directory.id, [tasters.id] as Set, superuser, null)
      db.currentTransaction()?.commitAndContinue()
      def stored = convertUtils.byPerson(orm)
    when: "the directory group is mapped to bakers too, while an admin adds orm to bakers in the person editor"
      groups.setMappings(directory.id, [tasters.id, bakers.id] as Set, superuser, null)
      def edited = raceWith {
        personSqlApi.updateV2(orm, new UpdatePerson().version(stored.version).groups([tasters.id, bakers.id]), superuser)
      }
    then: "the admin's change waited, and then made orm's place in bakers their own"
      edited.error == null
      edited.waited
      inGroup(orm, bakers.id)
      manual(orm, bakers.id)
    when: "the directory group stops putting orm in bakers"
      groups.setMappings(directory.id, [tasters.id] as Set, superuser, null)
    then: "orm stays, as the admin added them"
      inGroup(orm, bakers.id)
  }

  def "a group being made a group member manager group as a directory group is mapped to it waits, and is refused"() {
    given: "the portfolio admin switch is off, so a mapped group may not manage group members"
      def chago = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("chago ${ranName()}"), superPerson)
      def directory = groups.create('chago bakers', null, [] as Set)
      db.currentTransaction()?.commitAndContinue()
    when: "the directory group is mapped to it here, while an admin makes it a group member manager group"
      groups.setMappings(directory.id, [chago.id] as Set, superuser, null)
      def made = raceWith { makeManagers(chago.id) }
    then: "the admin's change waited, then saw the mapping"
      made.waited
      made.error instanceof GroupApi.GroupManagerRoleNeedsScimSwitch
      !managers(chago.id)
  }

  def "a mapping made as the switch it needs goes off waits for it, and is refused"() {
    given: "the portfolio admin switch is on, and juad's group manages the portfolio's group members"
      setSwitches(false, true)
      def juad = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("juad ${ranName()}")
        .addPortfolioRolesItem(io.featurehub.mr.model.PortfolioGroupRoleType.GROUP_MEMBER_MANAGER), superPerson)
      def directory = groups.create('juad managers', null, [] as Set)
      dropCommittedMappings(org.id)
      db.currentTransaction()?.commitAndContinue()
    when: "the switch goes off here, while the directory group is mapped to juad's group"
      configApi().updateConfigs([new UpdatedSystemConfig().key(ScimConfig.cfg_allow_portfolio_admin).value(false)
        .version(switchVersion(org.id, ScimConfig.cfg_allow_portfolio_admin))], superuser, false)
      def mapped = raceWith { groups.setMappings(directory.id, [juad.id] as Set, superuser, null) }
    then: "the mapping waited, then found the switch off"
      mapped.waited
      mapped.error instanceof ScimGroupApi.MappingNotAllowedException
      !hasMapping(directory.id)
  }

  def "a switch going off as a mapping that needs it is made waits for it, and is refused"() {
    given:
      setSwitches(false, true)
      def fwend = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("fwend ${ranName()}")
        .addPortfolioRolesItem(io.featurehub.mr.model.PortfolioGroupRoleType.GROUP_MEMBER_MANAGER), superPerson)
      def directory = groups.create('fwend managers', null, [] as Set)
      dropCommittedMappings(org.id)
      db.currentTransaction()?.commitAndContinue()
      def version = switchVersion(org.id, ScimConfig.cfg_allow_portfolio_admin)
    when: "the directory group is mapped to fwend's group here, while a superuser turns the switch off"
      groups.setMappings(directory.id, [fwend.id] as Set, superuser, null)
      def off = raceWith {
        configApi().updateConfigs([new UpdatedSystemConfig().key(ScimConfig.cfg_allow_portfolio_admin).value(false)
          .version(version)], superuser, false)
      }
    then: "turning it off waited, then counted the mapping"
      off.waited
      off.error instanceof io.featurehub.db.api.SystemConfigApi.UpdateSystemConfigFailedException
      off.error.message == 'remove the 1 mapping to portfolio admin and group member manager groups first'
      ScimSwitches.stored(org.id).second
  }

  def "two directory groups adding the same person take turns"() {
    given:
      def orm = person('orm')
      def morning = groups.create('omu&co morning', null, [] as Set)
      def evening = groups.create('omu&co evening', null, [] as Set)
      db.currentTransaction()?.commitAndContinue()
    when: "orm joins one here, while the identity provider adds orm to the other"
      groups.patch(morning.id, 'omu&co morning', null, new ScimMemberChanges(null, [orm] as Set, [] as Set), null)
      def joined = raceWith {
        groups.patch(evening.id, 'omu&co evening', null, new ScimMemberChanges(null, [orm] as Set, [] as Set), null)
      }
    then: "the second waited for orm's lock, as a recompute of orm takes it, so the two can't deadlock"
      joined.error == null
      joined.waited
      directoryGroupsOf(orm) == 2
  }

  def "an admin adding someone as their first directory group puts them there waits for it, and they stay, by hand"() {
    given: "kwong is in no directory group yet, and the directory group is mapped to bakers"
      def kwong = person('kwong')
      def directory = groups.create('isaan bakers', null, [] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
      db.currentTransaction()?.commitAndContinue()
    when: "the identity provider adds kwong to it here, while an admin adds kwong to bakers"
      groups.patch(directory.id, 'isaan bakers', null, new ScimMemberChanges(null, [kwong] as Set, [] as Set), null)
      def added = raceWith { groupSqlApi.addPersonsToGroup(bakers.id, [kwong], superuser, Opts.empty()) }
    then: "the admin's change waited for kwong's lock, then made kwong's place in bakers their own"
      added.error == null
      added.waited
      inGroup(kwong, bakers.id)
      manual(kwong, bakers.id)
  }

  def "an admin replacing a group's members as a directory group adds one of them and one who is going waits for it"() {
    given: "kwong is in bakers by hand, orm isn't in it, and a directory group with neither of them is mapped to it"
      def kwong = person('kwong')
      def orm = person('orm')
      groupSqlApi.addPersonsToGroup(bakers.id, [kwong], superuser, Opts.empty())
      def directory = groups.create('kohn kaen bakers', null, [] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
      db.currentTransaction()?.commitAndContinue()
      def replacement = groupSqlApi.getGroup(bakers.id, Opts.opts(FillOpts.Members), superPerson)
        .members([new Person().id(new PersonId().id(orm))])
    when: "the identity provider adds both to it here, while an admin replaces kwong with orm in bakers"
      groups.patch(directory.id, 'kohn kaen bakers', null, new ScimMemberChanges(null, [kwong, orm] as Set, [] as Set), null)
      def replaced = raceWith {
        groupSqlApi.updateGroupV1(bakers.id, replacement, null, true, false, false, superuser, Opts.empty())
      }
    then: "the admin's change waited, then made orm's place in bakers their own"
      replaced.error == null
      replaced.waited
      inGroup(orm, bakers.id)
      manual(orm, bakers.id)
    and: "it took away only kwong's place by hand: the directory group still puts them there"
      inGroup(kwong, bakers.id)
      !manual(kwong, bakers.id)
  }

  def "with no directory groups, a superuser an admin removes as a portfolio's admin group is made isn't left in it"() {
    given: "orm is a superuser by hand, the organisation has no directory groups, and a new portfolio has no admin group"
      dropDirectoryGroups(org.id)
      def orm = person('orm')
      groupSqlApi.addPersonsToGroup(superuserGroup.id, [orm], superuser, Opts.empty())
      def later = portfolioSqlApi.createPortfolio(new CreatePortfolio().name("keep silent ${ranName()}"), Opts.empty(), superuser)
      db.currentTransaction()?.commitAndContinue()
    when: "an admin removes orm from the superusers here, while the admin group is made"
      groupSqlApi.deletePersonFromGroup(superuserGroup.id, orm, Opts.empty())
      def made = raceWith { groupSqlApi.createGroup(later.id, new CreateGroup().name('keep silent admins').admin(true), superPerson) }
    then: "it waited to see whether they still are one"
      made.error == null
      made.waited
      !inGroup(orm, superuserGroup.id)
      !inGroup(orm, adminGroupOf(later.id).id)
    cleanup:
      forget(orm)
  }

  @CompileStatic
  static void dropDirectoryGroups(UUID orgId) {
    new QDbDirectoryGroup().organization.id.eq(orgId).delete()
  }

  /** the SQL [change] sends, in order */
  static List<String> sqlOf(Closure change) {
    List<String> sql = []
    LoggedSql.start()
    try {
      change()
    } finally {
      sql.addAll(LoggedSql.stop())
    }
    return sql
  }

  static int organisationLock(List<String> sql) {
    return sql.findIndexOf { it.contains('from fh_organization ') && it.contains('for update') }
  }

  // H2 doesn't lock the rows a foreign key names, so it can't show these deadlocks: the order of the SQL is checked
  @Unroll
  def "making #what locks the organisation before the insert locks whoever makes it"() {
    given: "a change to an existing setting, which locks whoever makes it, comes before one to a new setting"
      removeSetting(org.id, ScimConfig.cfg_seat_cap)
      def version = switchVersion(org.id, ScimConfig.cfg_allow_superuser)
      def changes = [
        'fh_portfolio': { portfolioSqlApi.createPortfolio(new CreatePortfolio().name("always wonder ${ranName()}"), Opts.empty(), superuser) },
        'fh_group'    : { groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("isaan ${ranName()}"), superPerson) },
        'fh_sysconfig': { configApi().updateConfigs([
          new UpdatedSystemConfig().key(ScimConfig.cfg_allow_superuser).value(true).version(version),
          new UpdatedSystemConfig().key(ScimConfig.cfg_seat_cap).value(88).version(-1L)], superuser, false) }
      ]
    when:
      def sql = sqlOf(changes[table])
      def write = sql.findIndexOf { it.contains("insert into ${table} ") || it.contains("update ${table} ") }
    then:
      write > 0
      organisationLock(sql) >= 0
      organisationLock(sql) < write
    where:
      what                        | table
      'a portfolio'               | 'fh_portfolio'
      'a group'                   | 'fh_group'
      'a change to the settings'  | 'fh_sysconfig'
  }

  def "resetting someone's password locks them and the admin in id order, before changing them"() {
    given:
      def ling = person('ling')
      def orm = person('orm')
      def auth = new AuthenticationSqlApi(convertUtils)
    when: "each resets the other's, so in one of the two the admin comes first"
      def both = [[ling, orm], [orm, ling]].collect { pair ->
        sqlOf { auth.resetPassword(pair[0], 'keep silent', pair[1], false) }
      }
    then:
      both.every { sql ->
        def locks = sql.findIndexValues { it.contains('from fh_person ') && it.contains('for update') }
        def update = sql.findIndexOf { it.contains('update fh_person ') }
        assert locks.size() == 2
        assert [ling, orm].sort().withIndex().every { id, pos -> sql[locks[pos] as int].contains(id.toString()) }
        assert update > locks[1]
        true
      }
  }

  def "someone whose directory group stops them being a superuser as a portfolio's admin group is made isn't left in it"() {
    given: "a directory group makes orm a superuser, and there is a new portfolio with no admin group"
      setSwitches(true, false)
      def orm = person('orm')
      def directory = groups.create('omu superusers', null, [orm] as Set)
      groups.setMappings(directory.id, [superuserGroup.id] as Set, superuser, null)
      def later = portfolioSqlApi.createPortfolio(new CreatePortfolio().name("always wonder ${ranName()}"), Opts.empty(), superuser)
      assert adminGroupOf(later.id) == null
      db.currentTransaction()?.commitAndContinue()
    when: "they leave the directory group here, while the admin group is made"
      groups.patch(directory.id, 'omu superusers', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
      def made = raceWith { groupSqlApi.createGroup(later.id, new CreateGroup().name('always wonder admins').admin(true), superPerson) }
    then: "it waited to see whether they still are one"
      made.error == null
      made.waited
      !inGroup(orm, superuserGroup.id)
      !inGroup(orm, adminGroupOf(later.id).id)
      inGroup(superuser, adminGroupOf(later.id).id)
    cleanup:
      forget(orm)
  }

  def "a change that is only slow, and takes none of this transaction's locks, isn't counted as waiting for them"() {
    when:
      def slow = raceWith { Thread.sleep(500); 'done' }
    then:
      slow.value == 'done'
      !slow.waited
  }

  void makeManagers(UUID groupId) {
    groupSqlApi.updateGroup(groupId, new UpdateGroup().version(storedGroup(groupId).version)
      .portfolioRoles([io.featurehub.mr.model.PortfolioGroupRoleType.GROUP_MEMBER_MANAGER] as Set),
      null, false, false, superuser, Opts.empty())
  }

  boolean managers(UUID groupId) {
    return storedGroup(groupId).portfolioRoles.contains(io.featurehub.mr.model.PortfolioGroupRoleType.GROUP_MEMBER_MANAGER)
  }

  @CompileStatic
  static DbGroup storedGroup(UUID groupId) {
    return new QDbGroup().id.eq(groupId).findOne()
  }

  def "with its switch on, a directory group can make someone a superuser, which also puts them in every portfolio admin group"() {
    given:
      setSwitches(true, false)
      def ling = person()
      def directory = groups.create('superusers', null, [ling] as Set)
    when:
      groups.setMappings(directory.id, [superuserGroup.id] as Set, superuser, null)
    then:
      inGroup(ling, superuserGroup.id)
      inGroup(ling, portfolioAdmin.id)
    and: "the switch can't be turned off while the mapping needs it"
      new ScimConfig(Mock(org.glassfish.hk2.api.IterableProvider)).presaveUpdateCheck(
        [new UpdatedSystemConfig().key(ScimConfig.cfg_allow_superuser).value(false)], org.id) ==
        'remove the 1 mapping to the superuser group first'
    when: "they leave the directory group"
      groups.patch(directory.id, 'superusers', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
    then:
      !inGroup(ling, superuserGroup.id)
      !inGroup(ling, portfolioAdmin.id)
  }

  def "a directory group that stops making someone a superuser leaves the portfolio admin groups an admin gave them"() {
    given: "an admin made Orm a portfolio admin by hand, and a directory group then made them a superuser"
      setSwitches(true, false)
      def orm = person('orm')
      groupSqlApi.addPersonsToGroup(portfolioAdmin.id, [orm], superuser, Opts.empty())
      def directory = groups.create('omu superusers', null, [orm] as Set)
      groups.setMappings(directory.id, [superuserGroup.id] as Set, superuser, null)
    when: "they leave the directory group"
      groups.patch(directory.id, 'omu superusers', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
    then: "they are no longer a superuser, but keep what the admin gave them"
      !inGroup(orm, superuserGroup.id)
      inGroup(orm, portfolioAdmin.id)
  }

  def "someone a directory group made a superuser isn't left an admin of a portfolio made meanwhile once it stops"() {
    given: "a directory group makes orm a superuser, and then a portfolio is made"
      setSwitches(true, false)
      def orm = person('orm')
      def directory = groups.create('omu superusers', null, [orm] as Set)
      groups.setMappings(directory.id, [superuserGroup.id] as Set, superuser, null)
      def later = portfolioSqlApi.createPortfolio(new CreatePortfolio().name("always wonder ${ranName()}"), Opts.empty(), superuser)
      def laterAdmin = adminGroupOf(later.id) ?: dbGroup(groupSqlApi.createGroup(later.id,
        new CreateGroup().name('always wonder admins').admin(true), superPerson).id)
      assert inGroup(orm, laterAdmin.id)
    when: "they leave the directory group"
      groups.patch(directory.id, 'omu superusers', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
    then: "they are an admin of neither portfolio"
      !inGroup(orm, superuserGroup.id)
      !inGroup(orm, portfolioAdmin.id)
      !inGroup(orm, laterAdmin.id)
    cleanup: "nothing of orm's is left for other specs, whatever was committed"
      forget(orm)
  }

  def "a superuser by hand who is left one only by a directory group loses the portfolios when it stops: #how"() {
    given: "orm is a superuser by hand, so an admin of every portfolio, and a directory group makes them one too"
      setSwitches(true, false)
      def orm = person('orm')
      groupSqlApi.addPersonsToGroup(superuserGroup.id, [orm], superuser, Opts.empty())
      def directory = groups.create('omu superusers', null, [orm] as Set)
      groups.setMappings(directory.id, [superuserGroup.id] as Set, superuser, null)
    and: "an admin takes them out of the superuser group by hand, leaving it to the directory group"
      removeSuperuserByHand(how, orm)
      assert inGroup(orm, superuserGroup.id)
      assert inGroup(orm, portfolioAdmin.id)
    when: "they leave the directory group"
      groups.patch(directory.id, 'omu superusers', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
    then: "they are no longer a superuser, nor an admin of the portfolio"
      !inGroup(orm, superuserGroup.id)
      !inGroup(orm, portfolioAdmin.id)
    cleanup: "nothing of orm's is left for other specs, whatever was committed"
      forget(orm)
    where:
      how << ['removing them from it', 'saving the group without them', 'saving the person without it']
  }

  def "a portfolio admin group a directory group gives is kept when its member stops being a superuser by hand: #how"() {
    given: "ling is a superuser by hand, and a directory group also makes them a portfolio admin"
      setSwitches(false, true)
      def ling = person()
      groupSqlApi.addPersonsToGroup(superuserGroup.id, [ling], superuser, Opts.empty())
      def directory = groups.create('pastry admins', null, [ling] as Set)
      groups.setMappings(directory.id, [portfolioAdmin.id] as Set, superuser, null)
    when: "an admin takes them out of the superuser group"
      removeSuperuserByHand(how, ling)
    then: "they are no longer a superuser, but the directory group still makes them an admin of the portfolio"
      !inGroup(ling, superuserGroup.id)
      inGroup(ling, portfolioAdmin.id)
      !manual(ling, portfolioAdmin.id)
    where:
      how << ['removing them from it', 'saving the group without them', 'saving the person without it']
  }

  /** some paths commit part way, so a rollback alone could leave [p] a superuser of the shared organisation */
  void forget(UUID p) {
    db.find(DbDirectoryGroupMember).where().eq('person.id', p).delete()
    db.find(DbGroupMember).where().eq('person.id', p).delete()
    db.currentTransaction()?.commitAndContinue()
  }

  void removeSuperuserByHand(String how, UUID p) {
    switch (how) {
      case 'removing them from it':
        assert groupSqlApi.deletePersonFromGroup(superuserGroup.id, p, Opts.empty()) != null
        break
      case 'saving the group without them':
        def g = groupSqlApi.getGroup(superuserGroup.id, Opts.opts(io.featurehub.db.api.FillOpts.Members), superPerson)
        assert groupSqlApi.updateGroupV1(superuserGroup.id, g.members(g.members.findAll { it.id.id != p }), null, true,
          false, false, superuser, Opts.empty()) != null
        break
      default:
        db.currentTransaction()?.commitAndContinue()
        def stored = convertUtils.byPerson(p)
        assert personSqlApi.updateV2(p, new UpdatePerson().version(stored.version).groups([portfolioAdmin.id]), superuser) != null
    }
  }

  def "a superuser keeps a portfolio admin group a directory group gave them when it stops giving it"() {
    given: "a directory group makes ling an admin of the portfolio, and then an admin makes them a superuser"
      setSwitches(false, true)
      def ling = person()
      def directory = groups.create('pastry admins', null, [ling] as Set)
      groups.setMappings(directory.id, [portfolioAdmin.id] as Set, superuser, null)
      groupSqlApi.addPersonsToGroup(superuserGroup.id, [ling], superuser, Opts.empty())
    when: "they leave the directory group"
      groups.patch(directory.id, 'pastry admins', null, new ScimMemberChanges([] as Set, [] as Set, [] as Set), null)
    then: "as a superuser, they stay an admin of every portfolio"
      inGroup(ling, superuserGroup.id)
      inGroup(ling, portfolioAdmin.id)
  }

  def "a group member manager who may not add someone doesn't make a directory group's membership of them manual"() {
    given: "fiona manages group members, and ling, also in a group member manager group, is put in bakers by a directory group"
      def managers = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name('pastry managers')
        .addPortfolioRolesItem(io.featurehub.mr.model.PortfolioGroupRoleType.GROUP_MEMBER_MANAGER), superPerson)
      def fiona = person('fiona')
      def ling = person()
      groupSqlApi.addPersonsToGroup(managers.id, [fiona, ling], superuser, Opts.empty())
      def directory = groups.create('bakers', null, [ling] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    when: "fiona adds ling to bakers, which a group member manager may not do"
      groupSqlApi.addPersonsToGroup(bakers.id, [ling], fiona, Opts.empty())
    then:
      !manual(ling, bakers.id)
    when: "the directory group lets them go"
      groups.delete(directory.id, null)
    then:
      !inGroup(ling, bakers.id)
  }

  def "a mapping left from before its switch went off gives nothing"() {
    given: "a mapping to the portfolio admin group made directly, as if the switch went off at the same moment"
      def ling = person()
      def directory = groups.create('pastry admins', null, [] as Set)
      new DbScimGroupMapping(findOrganization(), directoryGroup(directory.id), portfolioAdmin, superuser).save()
    when:
      groups.patch(directory.id, 'pastry admins', null, new ScimMemberChanges(null, [ling] as Set, [] as Set), null)
    then:
      !inGroup(ling, portfolioAdmin.id)
  }

  def "deleting a directory group takes its members out of the groups it put them in"() {
    given:
      def ling = person()
      def directory = groups.create('tasters', null, [ling] as Set)
      groups.setMappings(directory.id, [tasters.id, bakers.id] as Set, superuser, null)
    expect:
      inGroup(ling, tasters.id) && inGroup(ling, bakers.id)
    when:
      groups.delete(directory.id, null)
    then:
      !inGroup(ling, tasters.id)
      !inGroup(ling, bakers.id)
      groups.get(directory.id, false) == null
  }

  def "the superuser's list shows each directory group's members and mappings, filtered by name"() {
    given:
      def name = "fwend ${ranName()}"
      def directory = groups.create(name, null, [person(), person()] as Set)
      groups.setMappings(directory.id, [bakers.id] as Set, superuser, null)
    when:
      def page = groups.directoryGroups(name.toUpperCase(), 10, 0)
    then:
      page.total == 1
      page.groups[0].memberCount == 2
      page.groups[0].mappedGroups*.groupName == ['bakers']
    when:
      groups.setMappings(directory.id, [UUID.randomUUID()] as Set, superuser, null)
    then:
      thrown(ScimGroupApi.UnknownGroupException)
  }
}
