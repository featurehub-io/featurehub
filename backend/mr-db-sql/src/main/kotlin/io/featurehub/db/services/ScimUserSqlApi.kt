package io.featurehub.db.services

import io.featurehub.db.model.query.QDbDirectoryGroup
import io.ebean.DuplicateKeyException
import io.ebean.ExpressionList
import io.ebean.Query
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.ScimAttribute
import io.featurehub.db.api.ScimPeople
import io.featurehub.db.api.ScimPerson
import io.featurehub.db.api.ScimPersonChange
import io.featurehub.db.api.ScimQuery
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.ScimUserApi
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbDirectoryGroupMember
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbLogin
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.systemcfg.ScimConfig
import io.featurehub.mr.model.PersonType
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * People as an identity provider manages them through SCIM, in open source's one organisation.
 *
 * - Only `PERSON`s, and not FeatureHub's own internal ones (such as the migrator, which data migrations record as
 *   having made their changes): service accounts and internal people are invisible here, and no one can be given
 *   one of their addresses.
 * - Deactivating archives the person (which revokes their personal access tokens) and ends their sessions; their
 *   groups are kept, so activating them again gives back the access they had. Deleting also takes them out of every
 *   group. Either way the person stays on record, as FeatureHub keeps who changed what, and is returned as inactive.
 * - Activating someone, or creating an active person, may not take the organisation past scim.seat-cap. The count
 *   and the change are made holding the organisation's row lock, so two at once can't both fit under the cap.
 */
open class ScimUserSqlApi @Inject constructor(
  private val conversions: Conversions,
  private val scimTokens: ScimTokenApi,
  private val archiveStrategy: ArchiveStrategy,
) : ScimUserApi {
  companion object {
    private val log: Logger = LoggerFactory.getLogger(ScimUserSqlApi::class.java)
    const val MAX_EMAIL_LENGTH = 100
    const val MAX_NAME_LENGTH = 100
    const val MAX_EXTERNAL_ID_LENGTH = 200

    /** read when it is asked for, as it only is for such a change: off until a superuser turns it on */
    @JvmStatic
    fun allowsSuperuserEmailChange(organisationId: UUID): Boolean =
      ScimConfig.storedEnabled(QDbSystemConfig().id.orgId.eq(organisationId)
        .id.key.eq(ScimConfig.cfg_allow_superuser_email).findOne()?.value)

    /**
     * Whether SCIM may change [personId]'s email address. A superuser signs in with it, so whoever changes it in the
     * identity provider could take over their account: it may only change while every organisation they are a
     * superuser of allows that (scim.allow-superuser-email-change). Every one, as a person (and so their address) may
     * belong to more than one organisation, and the organisation changing it needn't be one they are a superuser of.
     */
    @JvmStatic
    fun superuserEmailChangeAllowed(personId: UUID): Boolean =
      QDbGroupMember().group.owningPortfolio.isNull.group.adminGroup.isTrue.group.whenArchived.isNull
        .person.id.eq(personId).findList().mapNotNull { it.group.owningOrganization?.id }.toSet()
        .all { allowsSuperuserEmailChange(it) }

    @JvmStatic
    fun checkSuperuserEmailChange(personId: UUID) {
      if (!superuserEmailChangeAllowed(personId)) {
        log.warn("scim: refused to change the email address of superuser {}", personId)
        throw ScimUserApi.NotAllowedException("a superuser's userName can only be changed by SCIM when the " +
          "organisation allows it (${ScimConfig.cfg_allow_superuser_email})")
      }
    }

    /** the same address, which a person may have been given in other capitals */
    @JvmStatic
    fun sameEmail(a: String?, b: String?): Boolean = a != null && b != null && a.equals(b, ignoreCase = true)

    /** the emails service accounts are given, which no person may have */
    val serviceAccountSuffixes = listOf("@admin.sa.featurehub.io", "@sdk.sa.featurehub.io")

    /** FeatureHub's own people, such as the migrator: never SCIM's */
    const val INTERNAL_SUFFIX = "@internal.featurehub.io"

    /** the addresses no one SCIM manages may have */
    val reservedSuffixes = serviceAccountSuffixes + INTERNAL_SUFFIX

    /** the people SCIM may see: people, and not FeatureHub's internal ones */
    @JvmStatic
    fun scimPeople(): QDbPerson =
      QDbPerson().personType.eq(PersonType.PERSON).raw("email not like ?", "%$INTERNAL_SUFFIX")

    private val emailPattern = Regex("^[^@\\s]+@[^@\\s]+$")

    /** active people and admin service accounts: what the seat cap counts */
    @JvmStatic
    fun activeSeats(): Int =
      QDbPerson().whenArchived.isNull.personType.`in`(PersonType.PERSON, PersonType.SERVICEACCOUNT).findCount()

    /** the change with its email lower cased, or an [ScimUserApi.InvalidException] saying what is wrong with it */
    @JvmStatic
    fun validated(change: ScimPersonChange): ScimPersonChange {
      val email = change.email.trim().lowercase()
      if (email.isEmpty() || email.length > MAX_EMAIL_LENGTH || !emailPattern.matches(email)) {
        throw ScimUserApi.InvalidException("userName must be an email address of at most $MAX_EMAIL_LENGTH characters")
      }
      if (reservedSuffixes.any { email.endsWith(it) }) {
        throw ScimUserApi.InvalidException("userName may not be a service account's or FeatureHub's own address")
      }
      val name = change.name?.trim()?.ifEmpty { null }
      if (name != null && name.length > MAX_NAME_LENGTH) {
        throw ScimUserApi.InvalidException("the name may be at most $MAX_NAME_LENGTH characters")
      }
      val externalId = change.externalId?.trim()?.ifEmpty { null }
      if (externalId != null && externalId.length > MAX_EXTERNAL_ID_LENGTH) {
        throw ScimUserApi.InvalidException("externalId may be at most $MAX_EXTERNAL_ID_LENGTH characters")
      }
      return ScimPersonChange(email, name, externalId, change.active)
    }
  }

  override fun find(query: ScimQuery?, startIndex: Int, count: Int): ScimPeople {
    // userName is looked up as SCIM keeps it, lower case, which the email index finds. Only if that finds no one is it
    // looked up again without case, for an address an admin typed in capitals: a search the index can't help. So a
    // filter that also matches someone else on another attribute (`userName eq ... or externalId eq ...`) finds only
    // them, and not a person whose address differs from the userName only in its capitals
    var q = people(query, exactEmail = true)
    var total = q.findCount()
    if (total == 0 && query != null && namesUserName(query)) {
      q = people(query, exactEmail = false)
      total = q.findCount()
    }
    if (count <= 0 || startIndex > total) return ScimPeople(total, listOf())

    val people = q.orderBy("whenCreated asc, id asc")
      .setFirstRow((startIndex - 1).coerceAtLeast(0))
      .setMaxRows(count)
      .findList()
    return ScimPeople(total, people.map { toScim(it) })
  }

  private fun people(query: ScimQuery?, exactEmail: Boolean): Query<DbPerson> {
    val q = scimPeople().query()
    query?.let { apply(it, q.where(), exactEmail) }
    return q
  }

  private fun namesUserName(query: ScimQuery): Boolean = when (query) {
    is ScimQuery.Eq -> query.attribute == ScimAttribute.USER_NAME
    is ScimQuery.And -> query.parts.any { namesUserName(it) }
    is ScimQuery.Or -> query.parts.any { namesUserName(it) }
  }

  private fun apply(query: ScimQuery, where: ExpressionList<DbPerson>, exactEmail: Boolean) {
    when (query) {
      is ScimQuery.Eq -> when (query.attribute) {
        // SCIM keeps emails lower case, but an admin may have typed one in capitals
        ScimAttribute.USER_NAME -> if (exactEmail) where.eq("email", query.value.trim().lowercase())
          else where.ieq("email", query.value.trim())
        ScimAttribute.EXTERNAL_ID -> where.eq("externalId", query.value)
        ScimAttribute.DISPLAY_NAME -> where.ieq("name", query.value)
      }
      is ScimQuery.And -> {
        val and = where.and()
        query.parts.forEach { apply(it, and, exactEmail) }
        and.endAnd()
      }
      is ScimQuery.Or -> {
        val or = where.or()
        query.parts.forEach { apply(it, or, exactEmail) }
        or.endOr()
      }
    }
  }

  override fun get(id: UUID): ScimPerson? =
    scimPeople().id.eq(id).findOne()?.let { toScim(it) }

  override fun create(change: ScimPersonChange): ScimPerson {
    val valid = validated(change)
    return try {
      createLocked(valid)
    } catch (e: DuplicateKeyException) {
      // the email or external id was taken at the same moment
      throw ScimUserApi.ConflictException("a person with this userName or externalId already exists")
    }
  }

  /**
   * Its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction
   * carries on.
   */
  @Transactional(noRollbackFor = [ScimUserApi.ConflictException::class, ScimUserApi.SeatCapException::class,
    ScimUserApi.VersionMismatchException::class])
  protected open fun createLocked(change: ScimPersonChange): ScimPerson {
    // without case, as an admin may have typed the address in capitals: it is still the same person
    val matching = QDbPerson().email.eq(change.email).forUpdate().findList().ifEmpty {
      // an address an admin typed in capitals. Looked for without a lock, as a search the email index can't help would
      // lock every row it reads on some databases, then whoever it finds is locked by id and checked again
      val ids = QDbPerson().select(QDbPerson.Alias.id).email.ieq(change.email).findList().map { it.id }
      if (ids.isEmpty()) listOf() else QDbPerson().id.`in`(ids).forUpdate().findList()
        .filter { it.email.equals(change.email, ignoreCase = true) }
    }
    if (matching.size > 1 || matching.any { it.personType != PersonType.PERSON || it.whenArchived == null }) {
      throw ScimUserApi.ConflictException("a person with this userName already exists")
    }
    val existing = matching.firstOrNull()

    checkExternalIdFree(change.externalId, existing?.id)

    if (change.active) {
      checkSeatCap()
    }

    val person = existing ?: DbPerson().apply {
      id = UUID.randomUUID()
      email = change.email
      personType = PersonType.PERSON
    }
    person.email = change.email
    person.name = change.name ?: person.name ?: change.email
    person.externalId = change.externalId
    person.whenArchived = if (change.active) null else (person.whenArchived ?: LocalDateTime.now())
    if (existing != null && change.active) forgetCredentials(person)
    person.save()

    log.info("scim: {} person {} ({})", if (existing == null) "created" else "activated again", person.id,
      if (change.active) "active" else "inactive")
    return toScim(person)
  }

  override fun replace(id: UUID, change: ScimPersonChange, expectedVersion: Long?): ScimPerson? {
    val valid = validated(change)
    return try {
      replaceLocked(id, valid, expectedVersion)
    } catch (e: DuplicateKeyException) {
      throw ScimUserApi.ConflictException("a person with this userName or externalId already exists")
    }
  }

  /**
   * The person's row is locked first, then the organisation's if the seat cap is counted: the order tokens use.
   * Its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction
   * carries on.
   */
  @Transactional(noRollbackFor = [ScimUserApi.ConflictException::class, ScimUserApi.SeatCapException::class,
    ScimUserApi.VersionMismatchException::class, ScimUserApi.NotAllowedException::class])
  protected open fun replaceLocked(id: UUID, change: ScimPersonChange, expectedVersion: Long?): ScimPerson? {
    val person = scimPeople().id.eq(id).forUpdate().findOne() ?: return null
    if (expectedVersion != null && expectedVersion != person.version) {
      throw ScimUserApi.VersionMismatchException()
    }

    // a superuser's address that SCIM may not change stays as it is when the request deactivates them: refusing it
    // would leave them active, as an identity provider deactivates with the whole user, address and all
    val email = if (change.email == person.email || sameEmail(change.email, person.email) ||
      superuserEmailChangeAllowed(id)) change.email else if (!change.active) {
      log.warn("scim: deactivating superuser {} without changing their email address, which SCIM may not change", id)
      person.email
    } else {
      checkSuperuserEmailChange(id)
      change.email
    }

    if (email != person.email) {
      // the index first; without case (no lock, and only when the address changes) for one typed in capitals
      if (QDbPerson().email.eq(email).id.ne(id).exists() || QDbPerson().email.ieq(email).id.ne(id).exists()) {
        throw ScimUserApi.ConflictException("a person with this userName already exists")
      }
    }
    checkExternalIdFree(change.externalId, id)

    val wasActive = person.whenArchived == null
    if (!wasActive && change.active) {
      checkSeatCap()
    }

    person.email = email
    person.name = change.name ?: person.name
    person.externalId = change.externalId

    when {
      wasActive && !change.active -> deactivate(person)
      !wasActive && change.active -> {
        // their old tokens stay revoked: archiving revoked them. And their old local password goes, as for someone
        // created again: they sign in with SSO, or an admin gives them a new password
        person.whenArchived = null
        forgetCredentials(person)
        person.save()
        log.info("scim: activated person {} again", id)
      }
      else -> person.save()
    }

    return toScim(person)
  }

  override fun delete(id: UUID, expectedVersion: Long?): Boolean = deleteLocked(id, expectedVersion)

  /**
   * Its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction
   * carries on.
   */
  @Transactional(noRollbackFor = [ScimUserApi.ConflictException::class, ScimUserApi.SeatCapException::class,
    ScimUserApi.VersionMismatchException::class])
  protected open fun deleteLocked(id: UUID, expectedVersion: Long?): Boolean {
    // their directory groups are locked before they are, in the order a group's change locks them (its group, then its
    // members), so a group change and this delete arriving together wait for each other rather than deadlock
    QDbDirectoryGroup().select(QDbDirectoryGroup.Alias.id)
      .id.`in`(QDbDirectoryGroupMember().select(QDbDirectoryGroupMember.Alias.directoryGroup.id).person.id.eq(id)
        .findList().map { it.directoryGroup.id })
      .orderBy().id.asc().forUpdate().findList()
    val person = scimPeople().id.eq(id).forUpdate().findOne() ?: return false
    if (expectedVersion != null && expectedVersion != person.version) {
      throw ScimUserApi.VersionMismatchException()
    }

    if (person.whenArchived == null) {
      deactivate(person)
    }
    // out of their directory groups too, or those would put them back
    QDbDirectoryGroupMember().person.id.eq(id).delete()
    val groups = QDbGroupMember().person.id.eq(id).delete()
    log.info("scim: deleted person {}: deactivated, and taken out of {} groups", id, groups)
    return true
  }

  /**
   * Someone deleted, perhaps for cause, comes back as a new person would: an old local password, or an invitation
   * they never used, must not let them in, so both go. They sign in with SSO, or an admin gives them a new password
   */
  private fun forgetCredentials(person: DbPerson) {
    person.password = null
    person.isPasswordRequiresReset = true
    person.token = null
    person.tokenExpiry = null
  }

  /** archives them, which revokes their personal access tokens, and ends their sessions */
  private fun deactivate(person: DbPerson) {
    archiveStrategy.archivePerson(person)
    QDbLogin().person.id.eq(person.id).delete()
    log.info("scim: deactivated person {}", person.id)
  }

  private fun checkExternalIdFree(externalId: String?, exceptPerson: UUID?) {
    if (externalId == null) return
    var others = QDbPerson().externalId.eq(externalId)
    if (exceptPerson != null) {
      others = others.id.ne(exceptPerson)
    }
    if (others.exists()) {
      throw ScimUserApi.ConflictException("a person with this externalId already exists")
    }
  }

  /**
   * With the organisation's row locked, so a second change waits for this one and counts it. The seats are counted in
   * a transaction of their own, begun once the lock is held: on MySQL and MariaDB at REPEATABLE READ, this
   * transaction's plain reads all see the snapshot its first one took, which can be from before the change it waited
   * for was committed, and would miss that change's person. (So it counts what is committed: SCIM's changes aren't
   * made inside a transaction of the caller's.)
   */
  private fun checkSeatCap() {
    val cap = scimTokens.seatCap() ?: return
    QDbOrganization().id.eq(conversions.organizationId()).forUpdate().findOne()
    if (activeSeatsNow() >= cap) {
      log.warn("scim: refused to add an active person, as the seat cap of {} is reached", cap)
      throw ScimUserApi.SeatCapException(cap)
    }
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  protected open fun activeSeatsNow(): Int = activeSeats()

  private fun toScim(person: DbPerson) = ScimPerson(
    id = person.id,
    email = person.email,
    name = person.name,
    externalId = person.externalId,
    active = person.whenArchived == null,
    version = person.version,
    whenCreated = person.whenCreated?.atZone(ZoneId.systemDefault())?.toInstant(),
    whenUpdated = person.whenUpdated?.atZone(ZoneId.systemDefault())?.toInstant(),
  )
}
