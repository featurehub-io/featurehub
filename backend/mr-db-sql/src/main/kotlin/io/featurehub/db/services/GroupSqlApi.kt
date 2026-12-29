package io.featurehub.db.services

import io.ebean.Database
import io.ebean.DuplicateKeyException
import io.ebean.PersistenceContextScope
import io.ebean.annotation.Transactional
import io.featurehub.db.api.*
import io.featurehub.db.model.*
import io.featurehub.db.model.query.*
import io.featurehub.mr.model.*
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.*

@Singleton
open class GroupSqlApi @Inject constructor(
  private val database: Database,
  private val convertUtils: Conversions,
  private val archiveStrategy: ArchiveStrategy
) : GroupApi, InternalGroupSqlApi {

  override fun isPersonMemberOfAnyPortfolioGroup(
    portfolioId: UUID,
    personId: UUID
  ): Boolean {
    return QDbGroup()
      .owningPortfolio.id.eq(portfolioId)
      .whenArchived.isNull
      .groupMembers
      .person.id.eq(personId).exists()
  }

  override fun portfolioRoles(personId: UUID, portfolio: UUID?): Set<PortfolioGroupRoleType> {
    val result: MutableSet<PortfolioGroupRoleType> = mutableSetOf()

    if (portfolio == null) return result

    QDbGroup()
      .select(QDbGroup.Alias.portfolioRoles)
      .owningPortfolio.id.eq(portfolio)
      .portfolioRoles.isNotNull
      .whenArchived.isNull
      .groupMembers.person.id.eq(personId).findList().forEach { group -> result.addAll(group.portfolioRoles) }

    return result
  }

  override fun isGroupMemberManagerInAnyPortfolio(personId: UUID): Boolean {
    return QDbGroup()
      .select(QDbGroup.Alias.portfolioRoles)
      .owningPortfolio.isNotNull
      .owningPortfolio.whenArchived.isNull
      .portfolioRoles.isNotNull
      .whenArchived.isNull
      .groupMembers.person.id.eq(personId).findList()
      .any { group -> group.portfolioRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) }
  }

  override fun isPersonMemberOfPortfolioGroup(portfolioId: UUID, personId: UUID): Boolean {
    return convertUtils.isPersonMemberOfPortfolioGroup(portfolioId, personId)
  }

  private fun isPersonMemberOfPortfolioAdminGroup(portfolio: DbPortfolio?, personId: UUID): Boolean {
    return if (portfolio == null) false else convertUtils.isPersonMemberOfPortfolioAdminGroup(portfolio.id, personId)
  }

  override fun getSuperuserGroup(orgId: UUID): Group? {
    val g = QDbGroup().owningOrganization.id
      .eq(orgId)
      .adminGroup.isTrue
      .owningPortfolio.isNull
      .groupMembers.person.fetch()
      .findOne()
    return if (g != null) { // make sure you are a user in at least one group otherwise you can't see this
      // group
      convertUtils.toGroup(g, Opts.opts(FillOpts.Members))!!
    } else null
  }

  override fun getPortfolioAdminGroup(portfolio: UUID): UUID? {
    return QDbGroup()
      .adminGroup.isTrue
      .owningPortfolio.id.eq(portfolio).findOne()?.id
  }

  override fun groupsPersonOrgAdminOf(personId: UUID): List<Group> {
    return QDbGroup().whenArchived
      .isNull.owningPortfolio
      .isNull.adminGroup
      .eq(true).groupMembers.person.id
      .eq(personId)
      .findList()
      .map { g: DbGroup? -> convertUtils.toGroup(g, Opts.empty())!! }
  }

  override fun orgsUserIn(personId: UUID): List<Organization> {
    return QDbOrganization()
      .or()
      .and().group.whenArchived
      .isNull.group.groupMembers.person.id
      .eq(personId)
      .endAnd()
      .and().portfolios.groups.whenArchived
      .isNull.portfolios.groups.groupMembers.person.id
      .eq(personId)
      .endAnd()
      .endOr()
      .findList()
      .map { o: DbOrganization? -> convertUtils.toOrganization(o, Opts.empty())!! }
  }

  override fun createOrgAdminGroup(orgId: UUID, groupName: String, whoCreated: Person): Group? {
    val org = QDbOrganization().id.eq(orgId).findOne()
    if (org == null
      || QDbGroup().whenArchived
        .isNull.owningPortfolio
        .isNull.owningOrganization.id
        .eq(orgId)
        .exists()
    ) {
      return null // already exists or org doesn't exist
    }
    val dbGroup = DbGroup.Builder()
      .name(groupName)
      .adminGroup(true)
      .whoCreated(convertUtils.byPerson(whoCreated))
      .owningOrganization(org).build()

    saveGroup(dbGroup)

    return convertUtils.toGroup(dbGroup, Opts.empty())!!
  }

  private fun adminGroupExistsForPortfolio(portfolioId: UUID): Boolean {
    return QDbGroup()
      .whenArchived.isNull
      .owningPortfolio.id.eq(portfolioId)
      .adminGroup.isTrue
      .exists()
  }

  @Throws(GroupApi.DuplicateGroupException::class)
  override fun createGroup(portfolioId: UUID, group: CreateGroup, whoCreated: Person?): Group? {

    val portfolio = convertUtils.byPortfolio(portfolioId) ?: return null

    // an admin portfolio already exists for this portfolio
    if (group.admin == true && adminGroupExistsForPortfolio(portfolioId)) {
      return null
    }

    val isAdmin = (group.admin == true)

    // the group may pass application level permissions, so we need to set those up. It can pass in
    // a collection of applications, we need to ensure those applications belong to the right portfolio
    // and the application ids are valid
    val personCreatedId = convertUtils.byPerson(whoCreated)
    val acls: MutableSet<DbAcl> = HashSet()

    group.applicationRoles?.let { appRoles ->
      val matchingApps = QDbApplication()
        .select(QDbApplication.Alias.id, QDbApplication.Alias.portfolio.id)
        .portfolio.id.eq(portfolioId)
        .id.`in`(appRoles.map { it.applicationId }.toList()).findList().associateBy { it.id }

      appRoles.forEach { appRole ->
        matchingApps[appRole.applicationId]?.let { foundApplication ->
          acls.add(
            DbAcl.Builder()
              .application(foundApplication)
              .roles(appRolesToString(appRole.roles))
              .build()
          )
        }
      }
    }

    // no environment roles as yet
    val dbGroup = DbGroup.Builder()
      .owningPortfolio(portfolio)
      .owningOrganization(portfolio.organization)
      .adminGroup(isAdmin)
      .name(group.name)
      .whoCreated(personCreatedId)
      .portfolioRoles(group.portfolioRoles)
      .groupRolesAcl(acls)
      .build()

    try {
      saveGroup(dbGroup)
    } catch (_: DuplicateKeyException) {
      throw GroupApi.DuplicateGroupException()
    }

    if (dbGroup.isAdminGroup) {
      copySuperusersToPortfolioGroup(dbGroup)
    }

    return convertUtils.toGroup(dbGroup, Opts.empty())!!
  }

  override fun superuserGroup(org: DbOrganization): DbGroup? {
    return superuserGroup(org.id)
  }

  override fun superuserGroup(orgId: UUID): DbGroup? {
    return QDbGroup().whenArchived
      .isNull.owningOrganization
      .id.eq(orgId).owningPortfolio
      .isNull.adminGroup
      .isTrue
      .findOne()
  }

  private fun superuserGroupMembers(org: DbOrganization): List<DbPerson> {
    val superuserGroup = superuserGroup(org)
    return QDbPerson().whenArchived.isNull.groupMembers.group.eq(superuserGroup).findList()
  }

  private fun isSuperuser(org: DbOrganization?, person: DbPerson?): Boolean {
    if (org == null || person == null) {
      return false
    }
    val superuserGroup = superuserGroup(org)
    return QDbPerson().groupMembers.group.eq(superuserGroup).id.eq(person.id).exists()
  }

  @Transactional
  private fun copySuperusersToPortfolioGroup(dbGroup: DbGroup) {
    val superuserGroup = superuserGroup(dbGroup.owningPortfolio!!.organization) ?: return
    // locked in id order, as a directory group's change locks them, then read again: one that stops someone being a
    // superuser meanwhile either finishes first, and they aren't added here, or waits, and then takes them out of here
    ScimMembership.lockPeople(superuserMemberships(superuserGroup).map { it.person.id })
    superuserMemberships(superuserGroup).forEach { superuser ->
      if (!QDbGroupMember().person.id.eq(superuser.person.id).group.id.eq(dbGroup.id).exists()) {
        val member = DbGroupMember(DbGroupMemberKey(superuser.person.id, dbGroup.id))
        // someone who is a superuser only through a directory group is admin here only through it too, so the row goes
        // when the directory group stops making them a superuser
        member.isManual = superuser.isManual
        member.save()
      }
    }
  }

  /** as they are in the database now, not as this transaction may have read them before */
  private fun superuserMemberships(superuserGroup: DbGroup): List<DbGroupMember> =
    QDbGroupMember().group.id.eq(superuserGroup.id).person.whenArchived.isNull
      .setPersistenceContextScope(PersistenceContextScope.QUERY).findList()

  override fun superuserOnlyFromDirectory(organisationId: UUID, personIds: Collection<UUID>) {
    if (personIds.isEmpty()) return
    val superuserGroup = superuserGroup(organisationId) ?: return
    val fromDirectory = QDbGroupMember().select(QDbGroupMember.Alias.person.id)
      .group.id.eq(superuserGroup.id).person.id.`in`(personIds.toSet()).manual.isFalse
      .findList().map { it.person.id }
    if (fromDirectory.isEmpty()) return
    // the portfolio admin rows that came with being a superuser by hand now come with the directory group instead.
    // Removing a superuser by hand always took all of them away, so none of them outlives the identity provider
    val adminGroups = QDbGroup().select(QDbGroup.Alias.id).adminGroup.isTrue.whenArchived.isNull
      .owningPortfolio.organization.id.eq(organisationId).findList().map { it.id }
    if (adminGroups.isEmpty()) return
    QDbGroupMember().person.id.`in`(fromDirectory).group.id.`in`(adminGroups).manual.isTrue.asUpdate()
      .set("manual", false).update()
  }

  override fun addPersonsToGroup(
    groupId: UUID,
    personIds: List<UUID>,
    personAdding: UUID,
    opts: Opts
  ): Group? {
    return addGroupMembers(groupId, personIds, personAdding, false, opts)
  }

  // the GroupResource has pre-checked these personIds belong to this organisation
  override fun systemAddPersonsToGroup(groupId: UUID, personIds: List<UUID>, opts: Opts): Group? {
    return addGroupMembers(groupId, personIds, null, false, opts)
  }

  override fun addPersonsToGroupWithValidate(
    groupId: UUID,
    personIds: List<UUID>,
    personAdding: UUID,
    opts: Opts
  ): Group? {
    return addGroupMembers(groupId, personIds, personAdding, true, opts)
  }

  // one transaction, so the locks taken on the people being added are held until they are in
  @Transactional
  fun addGroupMembers(
    groupId: UUID,
    personIds: List<UUID>,
    personAdding: UUID?,
    withValidate: Boolean,
    opts: Opts
  ): Group? {
    val foundGroup = QDbGroup()
      .select(
        QDbGroup.Alias.id, QDbGroup.Alias.owningPortfolio.id,
        QDbGroup.Alias.adminGroup, QDbGroup.Alias.owningPortfolio, QDbGroup.Alias.portfolioRoles
      )
      .id.eq(groupId)
      .owningOrganization.fetch(QDbOrganization.Alias.id)
      .whenArchived.isNull
      .findOne() ?: return null

    internalAddGroupMembers(foundGroup, personIds, withValidate, personAdding) ?: return null

    // we don't optimize for children or parents
    return convertUtils.toGroup(foundGroup, opts)
  }


  fun internalAddGroupMembers(
    dbGroup: DbGroup,
    personIds: List<UUID>,
    withValidate: Boolean,
    personAdding: UUID?,
//    opts: Opts
  ): DbGroup? {
    // if we are passed a personAdding, then we need to check if this person is in a group where the portfolioRoles include GROUP_MEMBER_MANAGER
    // if they are in such a group, then they can only add people who do not have membership in these groups (i.e. people who are themselves
    // not GROUP_MEMBER_MANAGERs) to groups which are not member manager groups. This sets certain groups aside as specifically for tagging folk as being
    // group managers, and they cannot add themselves or other members of their group to normal use groups and therefore escalate their priveleges.

    // no adding people to archived groups

    // only superusers can add to the superuser group, system's can add however (where personAdding is null)
    if (dbGroup.owningPortfolio == null && (personAdding != null && !convertUtils.personIsSuperAdmin(personAdding))) {
      return null
    }

    val groupId = dbGroup.id

    // the lock a SCIM recompute of them takes, before reading what they are in: a recompute removing a membership a
    // directory group gave them can't then delete it after it is made manual below
    ScimMembership.lockForHandChange(personIds, ScimMembership.organisationOf(dbGroup))

    // lets ensure we have a unique set of people: those the adder may put here, once the restrictions below are applied
    val uniqueIds = personIds.toSet().toMutableSet()

    // a Group Member Manager can add or remove any non-GMM user to/from ANY non-superadmin group. That is the purpose
    // of the role. They exist to add or remove people to and from groups. They can add themselves to other GMM groups,
    // or remove other GMM users

    if (personAdding != null
      && dbGroup.owningPortfolio != null
    ) {
      if (dbGroup.portfolioRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER)) {
        // we cannot add any users with membership in any non-GMM aware group
        // in the same portfolio
        val normalGroups = QDbGroup()
          .select(QDbGroup.Alias.id, QDbGroup.Alias.portfolioRoles)
          .id.ne(dbGroup.id)
          .owningPortfolio.eq(dbGroup.owningPortfolio)
          .whenArchived.isNull
          .findList()
          .filter { !it.portfolioRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) }
          .map { it.id }

        // if you are a group member of any portfolio group already which isn't a GMM group, you cannot
        // join this one
        if (normalGroups.isNotEmpty() && uniqueIds.isNotEmpty()) {
          QDbGroupMember()
            .select(QDbGroupMember.Alias.person.id)
            .setDistinct(true)
            .group.owningPortfolio.eq(dbGroup.owningPortfolio)
            .group.id.`in`(normalGroups)
            .person.id.`in`(uniqueIds).findList().forEach { personId ->
              uniqueIds.remove(personId.person.id)
            }
        }
      } else {
        // if you are a member of any GMM group, you cannot be allowed to join this group
        val groupsWithMemberManagers = QDbGroup()
          .select(QDbGroup.Alias.id, QDbGroup.Alias.portfolioRoles)
          .owningPortfolio.eq(dbGroup.owningPortfolio)
          .id.ne(dbGroup.id)
          .whenArchived.isNull
          .portfolioRoles.isNotNull.findList()
          .filter { dbg -> dbg.portfolioRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) }
          .map { it.id }

        if (groupsWithMemberManagers.isNotEmpty()) {
          QDbGroupMember()
            .select(QDbGroupMember.Alias.person.id)
            .setDistinct(true)
            .group.id.`in`(groupsWithMemberManagers)
            .findList().forEach { uniqueIds.remove(it.person.id) }
        }
      }
    }

    // folks who are already in this group aren't added again. Those a directory group put here are now also here by
    // hand, but only those the adder could have added: otherwise adding someone they may not would make a membership
    // that outlives the identity provider removing it
    val alreadyIn = if (personIds.isEmpty()) setOf() else QDbGroupMember()
      .select(QDbGroupMember.Alias.person.id)
      .person.id.`in`(personIds)
      .group.id.eq(groupId)
      .findList().map { it.person.id }.toSet()
    val byHand = uniqueIds.intersect(alreadyIn)
    // someone made a member by hand here was added, as far as the adder is concerned, so it isn't a refusal below
    val madeManual = if (byHand.isEmpty()) 0 else
      QDbGroupMember().group.id.eq(groupId).person.id.`in`(byHand).manual.isFalse.asUpdate()
        .set("manual", true).update()
    uniqueIds.removeAll(alreadyIn)

    if (uniqueIds.isNotEmpty()) {
      val realIds = QDbPerson().select(QDbPerson.Alias.id).id.`in`(uniqueIds).findList().map { it.id }

      if (realIds.isNotEmpty()) {
        updateGroupMembership(dbGroup, realIds)
      }
    } else if (withValidate && personIds.isNotEmpty() && madeManual == 0) {
      throw GroupApi.NoValidUsersToAddToGroup()
    }

    return dbGroup
  }

  @Transactional
  private fun updateGroupMembership(dbGroup: DbGroup, uniqueIds: Iterable<UUID>) {
    uniqueIds.forEach { personId ->
      DbGroupMember(DbGroupMemberKey(personId, dbGroup.id)).save()
    }

    // they actually got added from the superusers group, so
    // lets update the portfolios
    if (dbGroup.isAdminGroup && dbGroup.owningPortfolio == null) {
      val sc = SuperuserChanges(dbGroup.owningOrganization)
      sc.addedSuperuserPersonIds.addAll(uniqueIds)
      sc.ignoredGroups.add(dbGroup.id)
      updateSuperusersFromPortfolioGroups(sc)
    }
  }

  override fun getGroup(gid: UUID, opts: Opts, person: Person): Group? {
    return getGroup(gid, opts, person.id!!.id)
  }

  override fun getGroup(
    gid: UUID,
    opts: Opts,
    personId: UUID
  ): Group? {

    var eq = QDbGroup().id.eq(gid).groupMembers.person.fetch()

    if (!opts.contains(FillOpts.Archived)) {
      eq = eq.whenArchived.isNull
    }

    val one = eq.findOne()

    return if (one != null
      && (QDbGroup().id.eq(gid).groupMembers.person.whenArchived.isNull.groupMembers.person.id.eq(
        personId
      ).exists()
        || convertUtils.personIsSuperAdmin(personId)
        || isPersonMemberOfPortfolioAdminGroup(one.owningPortfolio, personId)
        || portfolioRoles(personId, one.owningPortfolio?.id).isNotEmpty()
        )
    ) {
      convertUtils.toGroup(one, opts)!!
    } else null
  }

  override fun findPortfolioAdminGroup(portfolioId: UUID, opts: Opts): Group? {
    var groupFinder = QDbGroup().owningPortfolio.id.eq(portfolioId)

    groupFinder = groupFinder.adminGroup.isTrue

    if (opts.contains(FillOpts.Members)) {
      groupFinder.groupMembers.person.fetch() // ensure we prefetch the users in the group
    }

    return convertUtils.toGroup(groupFinder.findOne(), opts)
  }

  override fun findOrganizationAdminGroup(orgId: UUID, opts: Opts): Group? {
    Conversions.nonNullOrganisationId(orgId)

    // there is only 1
    return convertUtils.toGroup(
      QDbGroup()
        .whenArchived.isNull
        .owningPortfolio.isNull
        .owningOrganization.id.eq(orgId)
        .owningOrganization.fetch(QDbOrganization.Alias.id)
        .adminGroup.isTrue
        .findOne(),
      opts
    )
  }

  override fun groupsWherePersonIsAnAdminMember(personId: UUID): List<Group> {
    return QDbGroup()
      .whenArchived.isNull
      .groupMembers.person.id.eq(personId)
      .adminGroup.isTrue
      .findList()
      .map { g: DbGroup? -> convertUtils.toGroup(g, Opts.empty())!! }
  }

  @Transactional
  override fun deleteGroup(gid: UUID) {
    Conversions.nonNullGroupId(gid)

    val group = QDbGroup().id.eq(gid).findOne()

    if (group != null) {
      archiveStrategy.archiveGroup(group)
    }
  }

  // one transaction, so a failed recompute leaves the membership as it was rather than removed with nothing put back
  @Transactional
  override fun deletePersonFromGroup(groupId: UUID, personId: UUID, opts: Opts): Group? {
    val person = convertUtils.byPerson(personId) ?: return null
    val member =
      QDbGroupMember().person.id.eq(personId).group.id.eq(groupId).group.whenArchived.isNull.group.fetch()
        .findOne() ?: return null
    val group = member.group

    // if it is an admin portfolio group, and they are a superuser, you can't remove them
    if (group.isAdminGroup && group.owningPortfolio != null && isSuperuser(
        group.owningPortfolio!!.organization,
        person
      )
    ) {
      return null
    }
    // the lock a SCIM recompute of them takes, before any of their memberships
    ScimMembership.lockForHandChange(listOf(person.id), ScimMembership.organisationOf(group))
    deleteMember(member)

    // a directory group may still put them in it through SCIM: removing someone by hand clears only that part
    ScimMembership.reapply(listOf(person.id), ScimMembership.organisationOf(group), this)

    // they actually got removed from the superusers group, so lets update the portfolios
    if (group.isAdminGroup && group.owningPortfolio == null) {
      if (!QDbGroupMember().person.id.eq(person.id).group.id.eq(group.id).exists()) {
        val sc = SuperuserChanges(group.owningOrganization)
        sc.removedSuperusers.add(person.id)
        updateSuperusersFromPortfolioGroups(sc)
      } else {
        superuserOnlyFromDirectory(group.owningOrganization.id, listOf(person.id))
      }
    }

    return convertUtils.toGroup(group, opts)!!
  }

  @Transactional
  private fun deleteMember(member: DbGroupMember) {
    member.delete()
  }

  /** a new group */
  @Transactional
  private fun saveGroup(group: DbGroup) {
    // before the insert locks whoever is making it: see ScimSwitches for the order
    ScimMembership.organisationOf(group)?.let { ScimSwitches.lock(it) }
    database.save(group)
  }

  @Deprecated("Does not enforce group member management", replaceWith = ReplaceWith("updateGroup"))
  @Throws(OptimisticLockingException::class, GroupApi.DuplicateGroupException::class, DuplicateUsersException::class)
  override fun updateGroupV1(
    gid: UUID,
    group: Group,
    appId: UUID?,
    updateMembers: Boolean,
    updateApplicationGroupRoles: Boolean,
    updateEnvironmentGroupRoles: Boolean,
    personMakingUpdate: UUID, // must have superuser or portfolio admin perms
    opts: Opts
  ): Group? {
    val dbGroup = convertUtils.byGroup(gid, opts)

    if (dbGroup != null && dbGroup.whenArchived == null) {
      if (dbGroup.version != group.version) {
        throw OptimisticLockingException()
      }

      group.name.let {
        dbGroup.name = it
      }

      transactionalGroupUpdateV1(
        group,
        updateMembers,
        updateApplicationGroupRoles,
        updateEnvironmentGroupRoles,
        dbGroup,
        appId,
        personMakingUpdate
      )
      return convertUtils.toGroup(dbGroup, opts)!!
    }
    return null
  }

  // there are too many updates
  @Transactional
  @Throws(DuplicateUsersException::class, GroupApi.DuplicateGroupException::class)
  private fun transactionalGroupUpdateV1(
    gp: Group,
    updateMembers: Boolean,
    updateApplicationGroupRoles: Boolean,
    updateEnvironmentGroupRoles: Boolean,
    group: DbGroup,
    appId: UUID?,
    personModifiyingUserGroup: UUID
  ) {
    var superuserChanges: SuperuserChanges? = null
    if (updateMembers) {
      superuserChanges = updateMembersOfGroup(gp, group, personModifiyingUserGroup)
    }
    var aclUpdates: AclUpdates? = null
    gp.environmentRoles.let {
      if (updateEnvironmentGroupRoles) {
        aclUpdates = updateEnvironmentMembersOfGroup(it, group)
      }
    }

    gp.applicationRoles.let { appRoles ->
      if (updateApplicationGroupRoles) {
        updateApplicationMembersOfGroup(appRoles, group, appId)
      }
    }

    try {
      updateGroup(group, aclUpdates)
    } catch (_: DuplicateKeyException) {
      throw GroupApi.DuplicateGroupException()
    }
    superuserChanges?.let { updateSuperusersFromPortfolioGroups(it) }
  }

  @Throws(OptimisticLockingException::class, GroupApi.DuplicateGroupException::class, DuplicateUsersException::class)
  override fun updateGroup(
    gid: UUID,
    group: UpdateGroup,
    appId: UUID?,
    updateApplicationGroupRoles: Boolean,
    updateEnvironmentGroupRoles: Boolean,
    updatedByPersonId: UUID,
    opts: Opts
  ): Group? {
    val dbGroup = convertUtils.byGroup(gid, opts) ?: return null

    if (dbGroup.whenArchived != null) {
      return null
    }

    if (dbGroup.version != group.version) {
      throw OptimisticLockingException()
    }

    if (!convertUtils.personIsSuperAdmin(updatedByPersonId) && !(dbGroup.owningPortfolio != null &&
        convertUtils.isPersonMemberOfPortfolioAdminGroup(dbGroup.owningPortfolio!!.id, updatedByPersonId))
    ) {
      return null
    }

    group.name.let { groupName ->
      if (groupName != null) {
        val trimmed = groupName.trim()
        if (!trimmed.isEmpty()) {
          dbGroup.name = trimmed
        }
      }
    }

    // we update the portfolio roles independently of the ACL rules because if done later, any updates to ACL
    // rules would not have been persisted. User will have to remove ACLs before making this group a group manager
    // one if they wish to do that
    val isGroupManagerGroup = dbGroup.portfolioRoles?.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) == true
    if (!isGroupManagerGroup &&
          (group.portfolioRoles == null || !transactionalPortfolioRolesUpdate(group, dbGroup))) {
      transactionalGroupUpdate(
        group,
        updateApplicationGroupRoles,
        updateEnvironmentGroupRoles,
        dbGroup,
        appId,
        updatedByPersonId
      )
    } else if (group.portfolioRoles != null) {
      transactionalPortfolioRolesUpdate(group, dbGroup)
    }

    return convertUtils.toGroup(dbGroup, opts)!!
  }

  @Transactional
  private fun transactionalPortfolioRolesUpdate(gp: UpdateGroup, group: DbGroup): Boolean {
    // we can update them to empty but null won't replace them.
    if (gp.portfolioRoles != null) {
      val newRoles = gp.portfolioRoles!!

      if (newRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER)) {
        if (!group.portfolioRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER)
        ) {
          // held until this commits, as a mapping being made takes it too: it waits for this, then sees the role and
          // checks the switch; or this waits for it, then sees the mapping
          ScimMembership.organisationOf(group)?.let { ScimSwitches.lock(it) }
          // if the group already has any ACLs, then we cannot add the Group Member Manager portfolio role.
          if (QDbAcl().group.id.eq(group.id).findCount() > 0) {
            // this is not allowed, tell the client layer
            throw GroupApi.CannotSetGroupManagerRoleOnAclGroup()
          }
          // a directory group's members would become member managers that SCIM may not make
          val organisationId = ScimMembership.organisationOf(group)
          if (organisationId != null && QDbScimGroupMapping().group.id.eq(group.id).exists() &&
            !ScimSwitches.stored(organisationId).second) {
            throw GroupApi.GroupManagerRoleNeedsScimSwitch()
          }
        }
        if (newRoles.size > 1) {
          throw GroupApi.CannotCombineGroupManagerRole()
        }
      }

      group.portfolioRoles = gp.portfolioRoles

      group.save()
      return group.portfolioRoles.contains(
        PortfolioGroupRoleType.GROUP_MEMBER_MANAGER
      )
    }

    return false
  }

  // there are too many updates
  @Transactional
  @Throws(DuplicateUsersException::class, GroupApi.DuplicateGroupException::class)
  private fun transactionalGroupUpdate(
    gp: UpdateGroup,
    updateApplicationGroupRoles: Boolean,
    updateEnvironmentGroupRoles: Boolean,
    group: DbGroup,
    appId: UUID?,
    updatedByPersonId: UUID,
  ) {
    var aclUpdates: AclUpdates? = null

    gp.environmentRoles.let {
      if (updateEnvironmentGroupRoles) {
        aclUpdates = updateEnvironmentMembersOfGroup(it, group)
      }
    }

    if (updateApplicationGroupRoles) {
      updateApplicationMembersOfGroup(gp.applicationRoles ?: listOf(), group, appId)
    }



    log.debug("Updating group {} by user {}", group.name, updatedByPersonId)

    try {
      updateGroup(group, aclUpdates)
    } catch (_: DuplicateKeyException) {
      throw GroupApi.DuplicateGroupException()
    }
  }

  // now we have to walk all the way down and remove these people from all admin portfolio groups
  override fun updateSuperusersFromPortfolioGroups(
    superuserChanges: SuperuserChanges
  ) {
    for (group in QDbGroup()
      .select(QDbGroup.Alias.id)
      .adminGroup.isTrue
      .whenArchived.isNull
      .owningPortfolio.isNotNull
      .owningPortfolio.organization.eq(superuserChanges.organization)
      .findList()) {
      if (superuserChanges.ignoredGroups.contains(group.id)) {
        continue
      }

      // remove any superusers
      if (superuserChanges.removedSuperusers.isNotEmpty()) {
        val removing = QDbGroupMember().group.id.eq(group.id).person.id.`in`(superuserChanges.removedSuperusers)
        // a directory group takes away only what it gave: never a membership an admin gave by hand
        if (superuserChanges.fromDirectory) removing.manual.isFalse.delete() else removing.delete()
      }

      if (superuserChanges.addedSuperuserPersonIds.isNotEmpty()) {
        superuserChanges.addedSuperuserPersonIds.forEach { newSuperuserPersonId ->
          if (!QDbGroupMember().person.id.eq(newSuperuserPersonId).group.id.eq(group.id).exists()) {
            val member = DbGroupMember(DbGroupMemberKey(newSuperuserPersonId, group.id))
            member.isManual = !superuserChanges.fromDirectory
            member.save()
          }
        }
      }

      // add superusers but only if they aren't there already
      if (superuserChanges.addedSuperusers.isNotEmpty()) {
        for (p in superuserChanges.addedSuperusers) {
          if (!QDbGroupMember().person.id.eq(p.id).group.id.eq(group.id).exists()) {
            DbGroupMember(DbGroupMemberKey(p.id, group.id)).save()
          }
        }
      }
    }

    // a directory group may still make someone who stopped being a superuser an admin of some portfolios: the
    // memberships it gives are put back, whatever order the caller removed and propagated in
    if (superuserChanges.removedSuperusers.isNotEmpty()) {
      ScimMembership.reapply(superuserChanges.removedSuperusers.toList(), superuserChanges.organization.id, this)
    }
  }

  private fun updateGroup(group: DbGroup, aclUpdates: AclUpdates?) {
    database.update(group)
    if (aclUpdates != null) {
      if (aclUpdates.updates.isNotEmpty()) {
        database.updateAll(aclUpdates.updates)
      }
      if (aclUpdates.deletes.isNotEmpty()) {
        database.deleteAll(aclUpdates.deletes)
      }
      if (aclUpdates.creates.isNotEmpty()) {
        database.saveAll(aclUpdates.creates)
      }
    }
  }

  private fun updateApplicationMembersOfGroup(
    updatedApplicationRoles: List<ApplicationGroupRole>, group: DbGroup, appId: UUID?
  ) {
    val desiredApplications: MutableMap<UUID, ApplicationGroupRole> = HashMap()
    val addedApplications: MutableSet<UUID> = HashSet()
    updatedApplicationRoles
      .forEach { role: ApplicationGroupRole ->
        if (appId == null || role.applicationId == appId) {
          desiredApplications[role.applicationId] = role
          addedApplications.add(role.applicationId) // ensure uniqueness
        }
      }

    var finder = QDbAcl().group.id.eq(group.id)

    finder = if (appId == null) {
      finder.application.isNotNull
    } else {
      finder.application.id.eq(appId)
    }

    finder.findList()
      .forEach { acl: DbAcl ->
        val egr = desiredApplications[acl.application.id]
        if (egr == null) { // we have it but we don't want it
          acl.delete()
//            removedAcls.add(acl)
        } else {
          // don't add this one, we already have it
          addedApplications.remove(egr.applicationId)
          // change the roles if necessary
          resetApplicationAcl(acl, egr)
          acl.update()
        }
      }

    // add ones that we want
    for (ae in addedApplications) {
      val app = convertUtils.byApplication(ae)
      if (app != null && app.portfolio.id == group.owningPortfolio?.id) {
        val acl = DbAcl.Builder().application(app).group(group).build()
        desiredApplications[ae]?.let { egr ->
          resetApplicationAcl(acl, egr)
        }

        acl.save()
      }
    }
  }

  private fun resetApplicationAcl(acl: DbAcl, egr: ApplicationGroupRole) {
    val newRoles = egr.roles.map { obj: ApplicationRoleType -> obj.name }.sorted().joinToString(",")

    if (acl.roles == null || newRoles != acl.roles) {
      acl.roles = newRoles
    }
  }

  override fun adminGroupsPersonBelongsTo(personId: UUID): List<DbGroup> {
    return QDbGroup().select(
      QDbGroup.Alias.owningPortfolio.id,
      QDbGroup.Alias.adminGroup
    )
      .adminGroup.isTrue  // only admin groups
      .groupMembers.person.id.eq(personId)
      .findList()
  }

  // we do it as a set of acl updates as a group can get a lot of permissions
  // across a lot of different environments, so its terribly inefficient to get
  // all of the environment acls for a group, best to get just the ones we are
  // updating
  private class AclUpdates {
    val updates = mutableListOf<DbAcl>()
    val deletes = mutableListOf<DbAcl>()
    val creates = mutableListOf<DbAcl>()
  }

  private fun updateEnvironmentMembersOfGroup(
    environmentRoles: List<EnvironmentGroupRole>, group: DbGroup
  ): AclUpdates {
    val desiredEnvironments: MutableMap<UUID, EnvironmentGroupRole> = HashMap()
    val addedEnvironments: MutableSet<UUID> = HashSet()
    val aclUpdates = AclUpdates()

    environmentRoles
      .forEach { role: EnvironmentGroupRole ->
        desiredEnvironments[role.environmentId] = role
        addedEnvironments.add(role.environmentId) // ensure uniqueness
      }

    QDbAcl().group
      .eq(group).environment.id
      .`in`(desiredEnvironments.keys)
      .findEach { acl: DbAcl ->
        // leave the application acl's alone
        if (acl.environment != null) {
          desiredEnvironments[acl.environment.id]?.let { egr ->
            // don't add this one, we already have it, we just need to update it
            addedEnvironments.remove(acl.environment.id)

            // if we have no roles, we need to remove the ACL
            if (egr.roles.isEmpty()) {
              aclUpdates.deletes.add(acl)
            } else {
              // change the roles if necessary
              resetEnvironmentAcl(acl, egr)
              aclUpdates.updates.add(acl)
            }
          }
        }
      }

    // add ones the new ones
    for (ae in addedEnvironments) {
      desiredEnvironments[ae]?.let { egr ->
        if (egr.roles.isNotEmpty()) {
          val env = convertUtils.byEnvironment(
            ae, Opts.opts(FillOpts.ApplicationIds, FillOpts.PortfolioIds)
          )

          if ((env != null) && (env.parentApplication.portfolio.id == group.owningPortfolio?.id)) {
            val acl = DbAcl.Builder().environment(env).group(group).build()
            resetEnvironmentAcl(acl, egr)
            aclUpdates.creates.add(acl)
          } else {
            log.error(
              "Attempting to add an environment that doesn't exist or doesn't belong to the same portfolio {}",
              ae
            )
          }
        }
      }
    }
    return aclUpdates
  }

  private fun resetEnvironmentAcl(acl: DbAcl, egr: EnvironmentGroupRole?) {
    val newRoles = EnvironmentPermissions.withRead(egr!!.roles).map { it.name }.sorted().joinToString(",")
    if (acl.roles == null || newRoles != acl.roles) {
      acl.roles = newRoles
    }
  }

  @Throws(DuplicateUsersException::class)
  private fun updateMembersOfGroup(gp: Group, group: DbGroup, personModifiyingUserGroup: UUID): SuperuserChanges? {
    val uuids = gp.members
      .filter { p: Person -> p.id != null }
      .map { p: Person ->
        p.id!!
          .id
      }.toSet()
    if (uuids.size != gp.members.size) {
      throw DuplicateUsersException()
    }
    val desiredPeople = gp.members
      .filter { p: Person -> p.id != null }
      .associateBy { it.id!!.id }

    // if this is the superuser group, we will have to remove these people from all portfolio groups
    // as well
    val removedPerson = mutableListOf<UUID>()

    // ensure no duplicates get through
    val addedPeople = gp.members.mapNotNull { it?.id?.id }.toMutableSet()

    val isSuperuserGroup = group.isAdminGroup && group.owningPortfolio == null

    val superusers =
      if (group.isAdminGroup && !isSuperuserGroup) superuserGroupMembers(group.owningPortfolio!!.organization)
        .map { obj: DbPerson -> obj.id } else listOf()

    QDbGroupMember().group.id.eq(group.id).person.fetch(QDbPerson.Alias.id).findList()
      .forEach { member: DbGroupMember ->
        val personId = member.person.id
        val p = desiredPeople[personId]
        if (p == null) { // delete them
          // can't delete superusers from portfolio group. if this is the superusergroup or
          // isn't an admin group, superusers will be empty
          if (!superusers.contains(personId)) {
            removedPerson.add(personId)
          }
        } else {
          addedPeople.remove(personId) // they are already there, remove them from list to add
        }
      }

    // if this is a portfolio admin group or a supsergroup group remove this user as they are a superuser and cannot remove themselves
    if (group.owningPortfolio == null || group.isAdminGroup) {
      removedPerson.remove(personModifiyingUserGroup)
    }

    // now remove the rest of them, having first taken the locks a SCIM recompute of them takes: of everyone being
    // added or removed at once, so they are all taken in one id order
    ScimMembership.lockForHandChange(removedPerson + addedPeople, ScimMembership.organisationOf(group))
    QDbGroupMember().group.id.eq(group.id).person.id.`in`(removedPerson).delete()

    // a directory group may still put some of them in it through SCIM: removing by hand clears only that part
    ScimMembership.reapply(removedPerson, ScimMembership.organisationOf(group), this)
    if (removedPerson.isNotEmpty()) {
      val stillIn = QDbGroupMember().select(QDbGroupMember.Alias.person.id).group.id.eq(group.id)
        .person.id.`in`(removedPerson).findList().map { it.person.id }.toSet()
      removedPerson.removeAll(stillIn)
      if (isSuperuserGroup) superuserOnlyFromDirectory(group.owningOrganization.id, stillIn)
    }

    internalAddGroupMembers(group, addedPeople.toList(), false,personModifiyingUserGroup)

    if (isSuperuserGroup) {
      val sc = SuperuserChanges(group.owningOrganization)
      sc.removedSuperusers.addAll(removedPerson)
      // we don't need to worry about the added ones as the internalAddGroupMembers did that, and it cleaned out the ones
      // that shouldn't have been processed.
      return sc
    }

    return null
  }

  override fun findGroups(portfolioId: UUID, filter: String?, ordering: SortOrder?, opts: Opts): List<Group> {
    Conversions.nonNullPortfolioId(portfolioId)
    var gFinder = QDbGroup().owningPortfolio.id.eq(portfolioId)
    if (filter != null && filter.trim().isNotEmpty()) {
      gFinder = gFinder.name.ilike("%" + filter.trim() + "%")
    }

    if (ordering != null) {
      if (ordering == SortOrder.ASC) {
        gFinder = gFinder.orderBy().name.asc()
      } else if (ordering == SortOrder.DESC) {
        gFinder = gFinder.orderBy().name.desc()
      }
    }

    if (!opts.contains(FillOpts.Archived)) {
      gFinder = gFinder.whenArchived.isNull
    }

    val groups = gFinder.findList()
      .map { g: DbGroup? -> convertUtils.toGroup(g, opts)!! }

    if (opts.contains(FillOpts.CountMembers) && groups.isNotEmpty()) {
      val counts = memberCounts(portfolioId)
      groups.forEach { it.memberCount = counts[it.id] ?: 0 }
    }

    return groups
  }

  /** How many active members each group of the portfolio has. Those with none are not in it. */
  private fun memberCounts(portfolioId: UUID): Map<UUID, Int> =
    QGroupMembersAgg()
      .select(QGroupMembersAgg.Alias.groupId, QGroupMembersAgg.Alias.counter)
      .groupId.isIn(QDbGroup().select(QDbGroup.Alias.id).owningPortfolio.id.eq(portfolioId).query())
      .person.whenArchived.isNull
      .findList().associate { it.groupId to it.counter }

  override fun updateAdminGroupForPortfolio(portfolioId: UUID, name: String) {
    QDbGroup()
      .whenArchived.isNull
      .owningPortfolio.id
      .eq(portfolioId)
      .and().adminGroup
      .isTrue
      .endAnd()
      .findOne()?.let { group: DbGroup ->
        group.name = name
        saveGroup(group)
      }
  }

  override fun groupUserIsManagerOf(personId: UUID, portfolioId: UUID): UUID? {
    val group = QDbGroup()
      .select(QDbGroup.Alias.id, QDbGroup.Alias.portfolioRoles)
      .groupMembers.person.id.eq(personId)
      .owningPortfolio.id.eq(portfolioId)
      .whenArchived.isNull
      .findList().firstOrNull { group ->
        group.portfolioRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER)
      }

    return group?.id
  }

  override fun findPortfolioOfGroup(groupId: UUID): UUID? {
    val groups = QDbGroup()
      .select(QDbGroup.Alias.owningPortfolio.id)
      .id.eq(groupId).findList()

    return if (groups.isEmpty()) null else groups.first().owningPortfolio?.id
  }

  override fun groupsCurrentUserCanAddUsersTo(
    personId: UUID,
    groupIds: List<UUID>
  ): List<UUID> {
    val portfolioIds = QDbGroupMember()
      .select(QDbGroupMember.Alias.group.owningPortfolio.id)
      .setDistinct(true)
      .group.adminGroup.isTrue
      .group.owningPortfolio.isNotNull
      .group.whenArchived.isNull
      .person.id.eq(personId)
      .findList().mapNotNull { it.group.owningPortfolio?.id }

    // find all groups in which this person is a member that are also
    // not archived, in the list passed and in valid portfolios and are
    // admin groups (i.e. they are portfolio admins). All superusers are
    // portfolio admins
    val matchedGroups =  QDbGroup()
      .select(QDbGroup.Alias.id)
      .id.`in`(groupIds)
      .whenArchived.isNull
      .owningPortfolio.id.`in`(portfolioIds)
      .findList()
      .map { it.id }.toMutableList()

    // now is the admin group included?
    QDbGroup()
      .select(QDbGroup.Alias.id)
      .id.`in`(groupIds)
      .whenArchived.isNull
      .owningPortfolio.isNull
      .groupMembers.person.id.eq(personId)
      .adminGroup.isTrue.findOne()?.let { matchedGroups.add(it.id) }

    return matchedGroups
  }

  companion object {
    private val log = LoggerFactory.getLogger(GroupSqlApi::class.java)

    @JvmStatic
    fun appRolesToString(roles: List<ApplicationRoleType>): String {

      return roles.map { obj -> obj.name }.sorted().joinToString(",")
    }
  }
}
