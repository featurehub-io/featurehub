package io.featurehub.db.services

import io.featurehub.mr.model.PortfolioGroupRoleType
import io.ebean.PersistenceContextScope
import io.ebean.annotation.Transactional
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbGroupMemberKey
import io.featurehub.db.model.query.QDbDirectoryGroupMember
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbScimGroupMapping
import io.featurehub.systemcfg.ScimConfig
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * The FeatureHub group memberships that directory groups give people through SCIM.
 *
 * A person is in a FeatureHub group through SCIM while they are in any directory group mapped to it. That is never
 * stored on its own: the membership row (fh_person_group_link) exists while an admin added them (`manual`) or a
 * mapping provides it, and is deleted only when neither does. [recompute] makes one person's rows match their
 * directory groups, holding their row lock, so two changes to the same person (say, two directory groups that both
 * map to one FeatureHub group, each losing them at once) can't each miss the other.
 *
 * Everything is worked out within one organisation, the one whose directory or groups changed: a server holding more
 * than one organisation (where a person can be in several) must never touch another organisation's memberships.
 *
 * The superuser group, portfolio admin groups and groups that manage a portfolio's group members are given through
 * SCIM only while their switch (scim.mapping.allow-superuser, scim.mapping.allow-portfolio-admin) is on now: a mapping left from before a switch was
 * turned off gives nothing, and saying so is logged as an error.
 */
object ScimMembership {
  private val log: Logger = LoggerFactory.getLogger(ScimMembership::class.java)

  /**
   * the switch a mapping to [group] needs, or null if it needs none. A group whose members manage the portfolio's
   * group members needs the portfolio admin switch too: they can put anyone in the portfolio's admin group
   */
  @JvmStatic
  fun switchNeeded(group: DbGroup): String? = when {
    group.isAdminGroup && group.owningPortfolio == null -> ScimConfig.cfg_allow_superuser
    group.isAdminGroup -> ScimConfig.cfg_allow_portfolio_admin
    group.portfolioRoles.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) -> ScimConfig.cfg_allow_portfolio_admin
    else -> null
  }

  private fun isSuperuserGroup(group: DbGroup) = group.isAdminGroup && group.owningPortfolio == null

  /** the organisation a FeatureHub group belongs to */
  @JvmStatic
  fun organisationOf(group: DbGroup): UUID? = group.owningOrganization?.id ?: group.owningPortfolio?.organization?.id

  /**
   * Before an admin adds people to, or removes them from, [organisationId]'s groups by hand: locks each of them, in id
   * order, as [recompute] does. A recompute holds a person's lock while it changes their memberships, so taking it here
   * before reading or changing any of them means the two take turns: a recompute can't delete a membership an admin has
   * just made manual, and neither waits on what the other holds. Everyone is locked, not only those a directory group
   * already puts somewhere: a directory group adding someone for the first time, not yet committed, holds their lock too.
   * That is so even in an organisation with no directory groups: making a portfolio's admin group takes the same locks
   * before it copies in the superusers, so one an admin is removing isn't left in it.
   */
  @JvmStatic
  fun lockForHandChange(personIds: Collection<UUID>, organisationId: UUID?) {
    if (personIds.isEmpty() || organisationId == null) return
    lockPeople(personIds)
  }

  /** locks each person, in id order, as everything that locks more than one of them does */
  @JvmStatic
  fun lockPeople(personIds: Collection<UUID>) {
    personIds.toSortedSet().forEach { QDbPerson().select(QDbPerson.Alias.id).id.eq(it).forUpdate().findOne() }
  }

  /**
   * After an admin removes people from [organisationId]'s groups by hand: anyone a directory group still puts in a
   * group is put back, not marked manual. Does nothing (one query) for people in none of its directory groups.
   */
  @JvmStatic
  fun reapply(personIds: Collection<UUID>, organisationId: UUID?, groups: InternalGroupSqlApi) {
    if (personIds.isEmpty() || organisationId == null) return
    val inDirectoryGroups = QDbDirectoryGroupMember().select(QDbDirectoryGroupMember.Alias.person.id)
      .person.id.`in`(personIds.toSet())
      .directoryGroup.organization.id.eq(organisationId)
      .findList().map { it.person.id }.toSet()
    if (inDirectoryGroups.isNotEmpty()) {
      recompute(inDirectoryGroups, organisationId, groups)
    }
  }

  /**
   * brings each person's memberships of [organisationId]'s groups in line with its directory groups, locking them in
   * id order
   */
  @JvmStatic
  @Transactional
  fun recompute(personIds: Collection<UUID>, organisationId: UUID, groups: InternalGroupSqlApi) {
    val switches = mutableMapOf<UUID, Pair<Boolean, Boolean>>()
    personIds.toSortedSet().forEach { personId ->
      // a change to the superuser group adds or removes portfolio admin groups too, which a mapping may also give, so
      // look again once after one
      if (recomputeOne(personId, organisationId, switches, groups)) {
        recomputeOne(personId, organisationId, switches, groups)
      }
    }
  }

  /** true if their superuser membership changed */
  private fun recomputeOne(
    personId: UUID,
    organisationId: UUID,
    switches: MutableMap<UUID, Pair<Boolean, Boolean>>,
    groups: InternalGroupSqlApi
  ): Boolean {
    QDbPerson().id.eq(personId).forUpdate().findOne() ?: return false

    val directoryGroups = QDbDirectoryGroupMember().select(QDbDirectoryGroupMember.Alias.directoryGroup.id)
      .person.id.eq(personId)
      .directoryGroup.organization.id.eq(organisationId)
      .findList().map { it.directoryGroup.id }

    val provided = if (directoryGroups.isEmpty()) mapOf() else
      QDbScimGroupMapping().directoryGroup.id.`in`(directoryGroups)
        .group.whenArchived.isNull
        .group.fetch()
        .findList()
        .map { it.group }
        // a mapping is only ever made to the directory group's own organisation's groups; checked again all the same
        .filter { organisationOf(it) == organisationId }
        .filter { group ->
          val switch = switchNeeded(group) ?: return@filter true
          val (superuser, portfolioAdmin) = switches.getOrPut(organisationId) { ScimSwitches.stored(organisationId) }
          val allowed = if (switch == ScimConfig.cfg_allow_superuser) superuser else portfolioAdmin
          if (!allowed) {
            log.error("scim: not adding person {} to group {} ({}): a directory group is mapped to it, but {} is off",
              personId, group.id, group.name, switch)
          }
          allowed
        }
        .associateBy { it.id }

    // read now, not from this transaction's cache: holding their lock, this is what they are in
    val links = QDbGroupMember().person.id.eq(personId).group.fetch()
      .setPersistenceContextScope(PersistenceContextScope.QUERY).findList()
      .filter { organisationOf(it.group) == organisationId }
    val linked = links.map { it.group.id }.toSet()

    val superuserChanges = mutableMapOf<UUID, SuperuserChanges>()

    // a superuser is in every portfolio admin group whatever their directory groups say, so while they stay one (by
    // hand, or through a directory group) those rows aren't theirs to remove
    val staysSuperuser = links.any { isSuperuserGroup(it.group) && (it.isManual || provided.containsKey(it.group.id)) } ||
      provided.values.any { isSuperuserGroup(it) }

    links.filter { !it.isManual && !provided.containsKey(it.group.id) }
      .filter { !(staysSuperuser && it.group.isAdminGroup && it.group.owningPortfolio != null) }
      .forEach { link ->
      QDbGroupMember().person.id.eq(personId).group.id.eq(link.group.id).delete()
      log.info("scim: person {} left group {} as no directory group puts them there", personId, link.group.id)
      if (isSuperuserGroup(link.group)) {
        superuserChanges.getOrPut(link.group.owningOrganization.id) { SuperuserChanges(link.group.owningOrganization).apply { fromDirectory = true } }
          .removedSuperusers.add(personId)
      }
    }

    provided.values.filter { !linked.contains(it.id) }.forEach { group ->
      val member = DbGroupMember(DbGroupMemberKey(personId, group.id))
      member.isManual = false
      member.save()
      log.info("scim: person {} joined group {} through a directory group", personId, group.id)
      if (isSuperuserGroup(group)) {
        superuserChanges.getOrPut(group.owningOrganization.id) { SuperuserChanges(group.owningOrganization).apply { fromDirectory = true } }
          .addedSuperuserPersonIds.add(personId)
      }
    }

    superuserChanges.values.forEach { groups.updateSuperusersFromPortfolioGroups(it) }
    return superuserChanges.isNotEmpty()
  }
}
