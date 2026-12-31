package io.featurehub.db.services

import io.ebean.Database
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.*
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbGroupMemberKey
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.*
import io.featurehub.db.password.PasswordSalter
import io.featurehub.mr.model.*
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.LocalDateTime
import java.util.*
import java.util.concurrent.ExecutionException

@Singleton
open class PersonSqlApi @Inject constructor(
  private val database: Database,
  private val convertUtils: Conversions,
  private val archiveStrategy: ArchiveStrategy,
  private val internalGroupSqlApi: InternalGroupSqlApi,
  private val personalAccessTokenApi: PersonalAccessTokenApi?,
) : PersonApi, InternalPersonApi {
  /**
   * For subclasses and tests that don't give the token API. Such an instance can't create an admin service account
   * or reset its token: a token API made here would not be the one the server is bound to (its caches, or another
   * implementation altogether), so those are refused instead.
   */
  constructor(
    database: Database, convertUtils: Conversions, archiveStrategy: ArchiveStrategy,
    internalGroupSqlApi: InternalGroupSqlApi
  ) : this(database, convertUtils, archiveStrategy, internalGroupSqlApi, null)

  private fun tokens(): PersonalAccessTokenApi = personalAccessTokenApi
    ?: throw UnsupportedOperationException("admin service account tokens need the bound PersonalAccessTokenApi")

  private val passwordSalter = PasswordSalter()

  @Throws(OptimisticLockingException::class)
  override fun update(id: UUID, person: Person, opts: Opts, updatedBy: UUID): Person? {
    val version = person.version ?: return null

    val dbPerson = updatePersonDetails(id, updatedBy, version, person.name,
      person.email, person.groups.mapNotNull { it.id }, false
    )

    return if (dbPerson != null) convertUtils.toPerson(dbPerson, opts) else null
  }

  override fun noUsersExist(): Boolean {
    // one of the database migrations adds a person of its own, so there is always that one
    return !QDbPerson(database).id.ne(nilUUID).exists()
  }


  inner class GroupChangeCollection {
    val groupsToAdd = mutableListOf<UUID>()
    val groupsToRemove = mutableListOf<UUID>()

    override fun toString(): String {
      return "to remove $groupsToRemove - to add $groupsToAdd"
    }
  }


  fun updatePersonDetails(
    personId: UUID,
    updatedBy: UUID,
    version: Long,
    name: String?,
    email: String?,
    groups: List<UUID>?,
    unarchive: Boolean
  ): DbPerson? {
    val updatingRecord = QDbPerson().id.eq(personId).findOne() ?: return null

    if (updatingRecord.personType == PersonType.SDKSERVICEACCOUNT) {
      return null
    }

    if (version != updatingRecord.version) {
      throw OptimisticLockingException()
    }

    name?.let {
      updatingRecord.name = it
    }

    if (updatingRecord.personType != PersonType.SERVICEACCOUNT) {
      // the admin app sends the address back on every save: one that is the same but for its capitals is left as it is,
      // as setting it would lower-case it, and someone whose address clashes with another's could then never be saved
      email?.let {
        if (!it.trim().equals(updatingRecord.email, ignoreCase = true)) {
          updatingRecord.email = it
        }
      }
    }

    val organization = convertUtils.dbOrganization()
    val groupChanges = GroupChangeCollection()
    val superuserChanges = SuperuserChanges(organization)

    // reactivate user?
    if (unarchive && updatingRecord.whenArchived != null) {
      updatingRecord.whenArchived = null
    }

    groups?.let { groupsTheyWant ->
      val adminGroupsUpdatingPersonBelongsTo = internalGroupSqlApi.adminGroupsPersonBelongsTo(updatedBy)

      val performedBySuperuser = adminGroupsUpdatingPersonBelongsTo.any { it.owningPortfolio == null }

      val portfoliosPerformingUserCanManage = adminGroupsUpdatingPersonBelongsTo
        .mapNotNull { it.owningPortfolio?.id }
        .toList()

      if (!performedBySuperuser && portfoliosPerformingUserCanManage.isEmpty()) {
        return null // why are they even here???
      }

      val superuserGroup = internalGroupSqlApi.superuserGroup(organization)

      val groupsAlreadyIn = QDbGroupMember()
        .select(QDbGroupMember.Alias.id.groupId)
        .person.id.eq(personId)
        .findList().map { it.id.groupId!! }


      // we start with a list of groups they want and remove the list of groups they are already in
      // and that gives us the list of groups they want to add
      val groupsTheyWantToAdd = with(groupsTheyWant.toMutableList()) {
        removeAll(groupsAlreadyIn)
        this
      }

      if (!performedBySuperuser) { // if the superuser isn't doing this, we need to check if its ok
        removeChangeIfOutsidePortfolioPermission(groupsTheyWantToAdd, portfoliosPerformingUserCanManage)
      }

      if (groupsTheyWantToAdd.contains(superuserGroup?.id) && performedBySuperuser) {
        superuserChanges.addedSuperuserPersonIds.add(personId)
      }

      // we start with a list of all the groups they are already in and subtract the groups they have told us they want.
      // the difference is the groups they no longer want
      val groupsTheyWantToRemove = with(groupsAlreadyIn.toMutableList()) {
        removeAll(groupsTheyWant)
        this
      }

      if (!performedBySuperuser) {
        removeChangeIfOutsidePortfolioPermission(groupsTheyWantToRemove, portfoliosPerformingUserCanManage)
      }

      if (groupsTheyWantToRemove.contains(superuserGroup?.id) && performedBySuperuser) {
        superuserChanges.removedSuperusers.add(personId)
      }

      groupChanges.groupsToAdd.addAll(groupsTheyWantToAdd)
      groupChanges.groupsToRemove.addAll(groupsTheyWantToRemove)

      log.debug("Changing groups for person $personId as $groupChanges")
    }

    updatePerson(updatingRecord, groupChanges, superuserChanges)

    return updatingRecord
  }

  override fun updateV2(personId: UUID, updatePerson: UpdatePerson, updatedBy: UUID): UUID? {
    val person = updatePersonDetails(
      personId, updatedBy, updatePerson.version, updatePerson.name,
      updatePerson.email, updatePerson.groups, updatePerson.unarchive == true
    )

    return if (person == null) null else personId
  }

  private fun removeChangeIfOutsidePortfolioPermission(
    groupsTheyWantToAdd: MutableList<UUID>,
    portfoliosPerformingUserCanManage: List<UUID>
  ) {
    val groupPortfolioMap =
      QDbGroup().id.`in`(groupsTheyWantToAdd)
        .select(QDbGroup.Alias.id, QDbGroup.Alias.owningPortfolio.id)
        .owningPortfolio.isNotNull
        .findList()
        .associate { it.id!! to it.owningPortfolio!!.id }

    // now we have to work through them to ensure they are allowed to add them
    groupsTheyWantToAdd.removeIf { groupId ->
      !portfoliosPerformingUserCanManage.contains(groupPortfolioMap[groupId])
    }
  }

  val nilUUID = UUID.fromString("00000000-0000-0000-0000-000000000000")

  override fun groupPortfolioIds(personId: UUID): Set<UUID> {
    return QDbGroupMember()
      .person.id.eq(personId)
      .group.whenArchived.isNull
      .group.owningPortfolio.whenArchived.isNull
      .group.fetch()
      .findList()
      .mapNotNull { it.group.owningPortfolio?.id }
      .toSet()
  }

  override fun superuserIds(): Set<UUID> {
    val superuserGroup = internalGroupSqlApi.superuserGroup(convertUtils.dbOrganization()) ?: return emptySet()

    return QDbGroupMember()
      .select(QDbGroupMember.Alias.id.personId)
      .group.id.eq(superuserGroup.id)
      .findList()
      .mapNotNull { it.id.personId }
      .toSet()
  }

  override fun search(
    filter: String?, sortOrder: SortOrder?, offset: Int, max: Int,
    pTypes: Set<PersonType?>,
    sortBy: SearchPersonSortBy?,
    opts: Opts,
    excludePersonIds: Set<UUID>,
    status: PersonStatus?
  ): PersonApi.PersonPagination {
    val searchOffset = offset.coerceAtLeast(0)
    val searchMax = max.coerceAtMost(MAX_SEARCH).coerceAtLeast(1)

    // set the limits
    var search = QDbPerson()
      .id.ne(nilUUID)

    if (excludePersonIds.isNotEmpty()) {
      search = search.id.notIn(excludePersonIds)
    }

    // set the filter if anything, make sure it is case insignificant
    if (filter != null) {
      val fil = filter.lowercase(Locale.getDefault())
      // name is mixed case, email is always lower case
      search = search.or().name.icontains(fil).email.contains(fil).endOr()
    }

    val personTypes = pTypes.filter { it != null && it != PersonType.SDKSERVICEACCOUNT }

    search = if (personTypes.isNotEmpty()) {
      if (personTypes.size == 1) search.personType.eq(personTypes.first()) else search.personType.`in`(personTypes)
    } else {
      search.personType.eq(PersonType.PERSON)
    }

    if (sortOrder != null) {
      if (sortBy == null || sortBy == SearchPersonSortBy.NAME) {
        search = if (sortOrder == SortOrder.ASC) {
          search.orderBy("upper(name) asc")
        } else {
          search.orderBy("upper(name) desc")
        }
      } else if (sortBy == SearchPersonSortBy.ACTIVATIONSTATUS) {
        search = if (sortOrder == SortOrder.ASC) {
          search.orderBy("(case when when_archived is null then 0 else 1 end) asc, upper(name) asc")
        } else {
          search.orderBy("(case when when_archived is null then 0 else 1 end) desc, upper(name) desc")
        }
      }
    }

    // many can have the same name (nobody has one until they register), and without an order among those the pages
    // could repeat some of them and leave others out
    search = search.orderBy().id.asc()

    search = when (status) {
      // the same rules as statusOf
      PersonStatus.ACTIVE -> search.whenArchived.isNull
        .or().token.isNull.and().whenLastAuthenticated.isNotNull.passwordRequiresReset.isFalse.endAnd().endOr()
      PersonStatus.INVITED -> search.whenArchived.isNull.token.isNotNull
        .or().whenLastAuthenticated.isNull.passwordRequiresReset.isTrue.endOr()
      PersonStatus.DEACTIVATED -> search.whenArchived.isNotNull
      null -> if (opts.contains(FillOpts.Archived)) search else search.whenArchived.isNull
    }

    val futureCount = search.findFutureCount()
    val futureList = search
      .setFirstRow(searchOffset).setMaxRows(searchMax)
      .findFutureList()

    return try {
      val org = convertUtils.dbOrganization()
      val dbPeople = futureList.get()
      val people = dbPeople.map { dbp: DbPerson? -> convertUtils.toPerson(dbp, org, opts)!! }

      val peopleGroupCount: Map<UUID, Int> =
        if (opts.contains(FillOpts.CountGroups)) findGroupCounts(dbPeople) else emptyMap()

      PersonApi.PersonPagination(
        futureCount.get(),
        if (opts.contains(FillOpts.CountGroups)) people.zip(dbPeople) { p, dbPerson ->
          toSearchPerson(p, peopleGroupCount).status(statusOf(dbPerson))
        } else emptyList(),
        if (!opts.contains(FillOpts.CountGroups)) people else emptyList(),
        dbPeople
          .filter { p -> p.token != null }
          .map { p -> PersonApi.PersonToken(p.token, p.id) },
        dbPeople
          .filter { p -> p.token != null && p.tokenExpiry != null && p.tokenExpiry.isBefore(now) }
          .map { obj -> obj.id },
      )
    } catch (e: InterruptedException) {
      log.error("Failed to execute search.", e)
      throw RuntimeException(e)
    } catch (e: ExecutionException) {
      log.error("Failed to execute search.", e)
      throw RuntimeException(e)
    }
  }

  // a registration token goes when they register, but not when they sign in with an identity provider instead. Someone
  // deactivated and then added again signed in before, and has to register again: they are asked for a new password
  private fun statusOf(person: DbPerson): PersonStatus = when {
    person.whenArchived != null -> PersonStatus.DEACTIVATED
    person.token != null && (person.whenLastAuthenticated == null || person.isPasswordRequiresReset) -> PersonStatus.INVITED
    else -> PersonStatus.ACTIVE
  }

  private fun findGroupCounts(dbPeople: List<DbPerson>) =
    QGroupMemberAgg()
      .select(QGroupMemberAgg.Alias.personId, QGroupMemberAgg.Alias.counter)
      .personId.`in`(dbPeople.map { it.id }).findList().associate {
        it.personId to it.counter
      }

  override fun findPeople(
    ids: List<UUID>,
    emailAddresses: List<String>
  ): Set<UUID> {
    return QDbPerson()
      .select(QDbPerson.Alias.id)
      .or()
      .email.`in`(emailAddresses.map { it.lowercase() })
      .id.`in`(ids)
      .endOr()
      .findList().map { it.id }.toSet()
  }

  override fun get(email: String, opts: Opts): Person? {
    if (email.contains("@")) {
      var search = QDbPerson().email.eq(email.trim().lowercase(Locale.ROOT))
      if (!opts.contains(FillOpts.Archived)) {
        search = search.whenArchived.isNull
      }
      return search.groupMembers.fetch()
        .findOneOrEmpty()
        .map { p: DbPerson? -> convertUtils.toPerson(p, opts) }
        .orElse(null)
    }
    val id = Conversions.checkUuid(email)
    return id?.let { get(it, opts) }
  }

  override fun get(id: UUID, opts: Opts): Person? {
    var search = QDbPerson().id.eq(id)

    if (!opts.contains(FillOpts.Archived)) {
      search = search.whenArchived.isNull
    }

    return search.groupMembers.fetch()
      .findOne()?.let { convertUtils.toPerson(it, opts) }
  }

  override fun getByToken(token: String, opts: Opts): Person? {
    val person = QDbPerson().whenArchived.isNull.token.eq(token).findOne()
    return if (person != null && person.tokenExpiry.isAfter(now)) {
      convertUtils.toPerson(person, opts)!!
    } else null
  }

  protected val now: LocalDateTime get() = LocalDateTime.now()

  @Throws(PersonApi.DuplicatePersonException::class)
  override fun create(email: String, name: String?, createdBy: UUID?): PersonApi.PersonToken? {
    val created = if (createdBy == null) null else convertUtils.byPerson(createdBy)
    if (createdBy != null && created == null) {
      return null
    }
    val personToken: PersonApi.PersonToken
    val onePerson = QDbPerson().email.eq(email.trim().lowercase(Locale.ROOT)).findOne()
    if (onePerson == null) {
      val token = UUID.randomUUID().toString()
      val builder = DbPerson.Builder()
        .email(email.trim().lowercase(Locale.ROOT))
        .name(name)
        .token(token)
        .tokenExpiry(now.plusDays(7))
      if (created != null) {
        builder.whoCreated(created)
      }
      val person = builder.build()
      updatePerson(person)
      personToken = PersonApi.PersonToken(person.token, person.id)
    } else if (onePerson.whenArchived != null) {
      onePerson.whenArchived = null
      onePerson.token = UUID.randomUUID().toString() // ensures it gets past registration again
      onePerson.tokenExpiry = now.plusDays(7) // registering cleared it, or it is from the first time they were added
      onePerson.name = name
      onePerson.isPasswordRequiresReset = true
      if (created != null) {
        onePerson.whoCreated = created
      }
      updatePerson(onePerson)
      personToken = PersonApi.PersonToken(onePerson.token, onePerson.id)
    } else {
      throw PersonApi.DuplicatePersonException()
    }
    return personToken
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  override fun createServicePerson(name: String, createdBy: UUID?): CreatedServicePerson? {
    val tokens = tokens()
    // the organisation's row first, as its token's create takes it before the people it touches: saving the account
    // takes a key lock on the admin making it, and that admin's own token create, taking the organisation and then
    // them, would otherwise wait on this as this waits on it
    QDbOrganization().select(QDbOrganization.Alias.id).id.eq(convertUtils.organizationId()).forUpdate().findOne()

    val created = if (createdBy == null) null else convertUtils.byPerson(createdBy)
    if (createdBy != null && created == null) {
      return null
    }

    val servicePerson = DbPerson()
    servicePerson.name = name
    with(servicePerson) {
      id = UUID.randomUUID()
      email = "${id}@admin.sa.featurehub.io"
      personType = PersonType.SERVICEACCOUNT
      whoChanged = created
      save()
    }

    // in this transaction, so if the token can't be made (tokens are turned off, or full isn't allowed) neither is
    // the account
    val token = tokens.createForAdminServiceAccount(servicePerson.id, ADMIN_SERVICE_ACCOUNT_TOKEN_NAME)

    return CreatedServicePerson(convertUtils.toPerson(servicePerson)!!, token.token, token.whenExpires)
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  override fun resetServicePersonToken(serviceAccountId: UUID): CreatedServicePerson? {
    val tokens = tokens()
    // the organisation's row first, as the new token's create takes it before the account's: locking the account here
    // first would take the two the other way round
    QDbOrganization().select(QDbOrganization.Alias.id).id.eq(convertUtils.organizationId()).forUpdate().findOne()
    // locked before its tokens are touched, as archiving and moving its old tokens lock it: so a reset waits for a
    // move of its old tokens in progress, and then revokes what was moved, and the locks are always taken in one order
    val search = QDbPerson().id.eq(serviceAccountId)
      .personType.eq(PersonType.SERVICEACCOUNT)
      .whenArchived.isNull.forUpdate().findOne()

    if (search != null) {
      // a reset replaces every token the account has with one new one, as it always has. Any login row is a token
      // from before they were personal access tokens that the migration didn't move: it goes too
      QDbLogin().person.eq(search).delete()
      tokens.revokeAll(search.id, null)
      // the new token replaces every one the account had, including one that had already expired, which revoking all
      // leaves as it was: it is marked revoked here, so the producer doesn't tell anyone it expired once it has been
      // replaced. And the notices about them all are done with
      val now = tokens.now()
      QDbPersonalAccessToken().person.id.eq(search.id).organization.id.eq(convertUtils.organizationId())
        .whenRevoked.isNull.whenExpires.le(now).asUpdate().set("whenRevoked", now).update()
      NotificationSqlApi.resolveTokenNotificationsOf(search.id, now, convertUtils.organizationId())
      val token = tokens.createForAdminServiceAccount(search.id, ADMIN_SERVICE_ACCOUNT_TOKEN_NAME)
      return CreatedServicePerson(convertUtils.toPerson(search)!!, token.token, token.whenExpires)
    }

    return null
  }

  /**
   * This person will be fully formed, not token. Usually used only for testing.
   */
  @Throws(PersonApi.DuplicatePersonException::class)
  fun createPerson(email: String?, name: String?, password: String?, createdById: UUID?, opts: Opts?): Person? {
    if (email == null) {
      return null
    }
    val created = if (createdById == null) null else convertUtils.byPerson(createdById)
    if (createdById != null && created == null) {
      return null
    }
    return if (!QDbPerson().email.eq(email.trim().lowercase(Locale.ROOT)).exists()) {
      val builder = DbPerson.Builder()
        .email(email.trim().lowercase(Locale.ROOT))
        .name(name)
      if (created != null) {
        builder.whoCreated(created)
      }
      val person = builder.build()
      passwordSalter.saltPassword(password, DbPerson.DEFAULT_PASSWORD_ALGORITHM)
        .ifPresent { pwd: String? -> person.password = pwd }
      person.passwordAlgorithm = DbPerson.DEFAULT_PASSWORD_ALGORITHM
      updatePerson(person)
      convertUtils.toPerson(person, opts!!)
    } else {
      throw PersonApi.DuplicatePersonException()
    }
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  private fun updatePerson(
    p: DbPerson,
    groupChangeCollection: GroupChangeCollection? = null,
    superuserChanges: SuperuserChanges? = null
  ) {
    database.save(p)

    if (groupChangeCollection != null) {
      if (groupChangeCollection.groupsToRemove.isNotEmpty()) {
        // the lock a SCIM recompute of them takes, before any of their memberships
        ScimMembership.lockForHandChange(listOf(p.id), convertUtils.organizationId())
        QDbGroupMember().person.id.eq(p.id).group.id.`in`(groupChangeCollection.groupsToRemove).delete()
        // a directory group may still put them in some of these through SCIM: removing by hand clears only that part
        ScimMembership.reapply(listOf(p.id), convertUtils.organizationId(), internalGroupSqlApi)
      }

      if (groupChangeCollection.groupsToAdd.isNotEmpty()) {
        // the lock a SCIM recompute of them takes, in this transaction and before their memberships are read: otherwise
        // a directory group letting them go could delete a membership this is about to make manual, or add one this is
        // about to add, and the admin's addition would be lost
        ScimMembership.lockForHandChange(listOf(p.id), convertUtils.organizationId())
        groupChangeCollection.groupsToAdd.forEach { g ->
          val existing = QDbGroupMember().person.id.eq(p.id).group.id.eq(g).findOne()
          if (existing == null) {
            DbGroupMember(DbGroupMemberKey(p.id, g)).save()
          } else if (!existing.isManual) {
            // a directory group already puts them there: now an admin has too
            QDbGroupMember().person.id.eq(p.id).group.id.eq(g).asUpdate().set("manual", true).update()
          }
        }
      }
    }

    if (superuserChanges != null) {
      // still a superuser through a directory group: they keep the portfolio admin groups that go with it
      val stillSuperusers = superuserChanges.removedSuperusers.filter { personId ->
        internalGroupSqlApi.superuserGroup(superuserChanges.organization)?.let { group ->
          QDbGroupMember().person.id.eq(personId).group.id.eq(group.id).exists()
        } ?: false
      }
      superuserChanges.removedSuperusers.removeAll(stillSuperusers.toSet())
      internalGroupSqlApi.superuserOnlyFromDirectory(superuserChanges.organization.id, stillSuperusers)
      internalGroupSqlApi.updateSuperusersFromPortfolioGroups(superuserChanges)
    }
  }

  override fun delete(email: String, deleteGroups: Boolean): Boolean {
    return QDbPerson().email.eq(email.trim().lowercase(Locale.ROOT)).findOne()?.let { p ->
      if (p.personType == PersonType.SDKSERVICEACCOUNT) {
        false  // can't delete sdk service accounts even if you know their email!
      } else {
        archiveStrategy.archivePerson(p)
        // remove all of their tokens
        QDbLogin().person.id.eq(p.id).delete()
        if (deleteGroups) {
          QDbGroupMember().person.id.eq(p.id).delete()
          // or a directory group would put them back in its groups
          QDbDirectoryGroupMember().person.id.eq(p.id).delete()
        }
        true
      }
    } ?: false
  }


  companion object {
    private val log = LoggerFactory.getLogger(PersonSqlApi::class.java)
    const val MAX_SEARCH = 100
    /** the name of the token creating or resetting an admin service account gives it */
    const val ADMIN_SERVICE_ACCOUNT_TOKEN_NAME = "Admin service account token"

    fun toSearchPerson(person: Person, groupCountsByPersonId: Map<UUID, Int>): SearchPerson {
      return SearchPerson()
        .personType(person.personType!!)
        .id(person.id!!.id)
        .email(person.email!!)
        .name(person.name!!)
        .version(person.version!!)
        .whenLastAuthenticated(person.whenLastAuthenticated)
        .whenDeactivated(person.whenArchived)
        .whenLastSeen(person.whenLastSeen)
        // whether they are only invited isn't known from this: whoever knows sets it
        .status(if (person.whenArchived == null) PersonStatus.ACTIVE else PersonStatus.DEACTIVATED)
        .groupCount(groupCountsByPersonId[person.id!!.id] ?: 0)
    }
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  override fun createSdkServiceAccountUser(name: String, createdBy: DbPerson, archived: Boolean): DbPerson {
    val servicePerson = DbPerson()
    servicePerson.name = name
    with(servicePerson) {
      id = UUID.randomUUID()
      email = "${id}@sdk.sa.featurehub.io"
      personType = PersonType.SDKSERVICEACCOUNT
      whoChanged = createdBy
      if (archived) { // only used when migrating old service accounts
        whenArchived = now
      }
      save()
    }

    return servicePerson
  }


  override fun deleteSdkServiceAccountUser(personId: UUID, createdBy: DbPerson) {
    QDbPerson().id.eq(personId).findOne()?.let {
      it.whoChanged = createdBy
      it.whenArchived = now
      it.save()
    }
  }

  override fun updateSdkServiceAccountUser(personId: UUID, updatedBy: DbPerson, name: String) {
    QDbPerson().id.eq(personId)
      .asUpdate()
      .set(QDbPerson.Alias.name, name)
      .set(QDbPerson.Alias.whoChanged, updatedBy.id)
      .update()
  }

  override fun findSuperUserToBlame(orgId: UUID): DbPerson {
    val superuserGroup = internalGroupSqlApi.superuserGroup(orgId)!!

    return QDbPerson().select(QDbPerson.Alias.id).groupMembers.group.id.eq(superuserGroup.id).setMaxRows(1).findList()
      .first()
  }
}
