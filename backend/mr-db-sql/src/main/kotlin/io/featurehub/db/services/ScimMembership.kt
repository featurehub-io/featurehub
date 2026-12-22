package io.featurehub.db.services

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
 * The superuser group and portfolio admin groups are given through SCIM only while their switch
 * (scim.mapping.allow-superuser, scim.mapping.allow-portfolio-admin) is on now: a mapping left from before a switch was
 * turned off gives nothing, and saying so is logged as an error.
 */
object ScimMembership {
  private val log: Logger = LoggerFactory.getLogger(ScimMembership::class.java)

  /** the switch a mapping to [group] needs, or null if it needs none */
  @JvmStatic
  fun switchNeeded(group: DbGroup): String? = when {
    !group.isAdminGroup -> null
    group.owningPortfolio == null -> ScimConfig.cfg_allow_superuser
    else -> ScimConfig.cfg_allow_portfolio_admin
  }

  private fun isSuperuserGroup(group: DbGroup) = group.isAdminGroup && group.owningPortfolio == null

  /**
   * After an admin removes people from groups by hand: anyone a directory group still puts in a group is put back,
   * not marked manual. Does nothing (one query) for people in no directory group.
   */
  @JvmStatic
  fun reapply(personIds: Collection<UUID>, groups: InternalGroupSqlApi) {
    if (personIds.isEmpty()) return
    val inDirectoryGroups = QDbDirectoryGroupMember().select(QDbDirectoryGroupMember.Alias.person.id)
      .person.id.`in`(personIds.toSet()).findList().map { it.person.id }.toSet()
    if (inDirectoryGroups.isNotEmpty()) {
      recompute(inDirectoryGroups, groups)
    }
  }

  /** brings each person's memberships in line with their directory groups, locking them in id order */
  @JvmStatic
  @Transactional
  fun recompute(personIds: Collection<UUID>, groups: InternalGroupSqlApi) {
    val switches = mutableMapOf<UUID, Pair<Boolean, Boolean>>()
    personIds.toSortedSet().forEach { personId ->
      // a change to the superuser group adds or removes portfolio admin groups too, which a mapping may also give, so
      // look again once after one
      if (recomputeOne(personId, switches, groups)) {
        recomputeOne(personId, switches, groups)
      }
    }
  }

  /** true if their superuser membership changed */
  private fun recomputeOne(
    personId: UUID,
    switches: MutableMap<UUID, Pair<Boolean, Boolean>>,
    groups: InternalGroupSqlApi
  ): Boolean {
    QDbPerson().id.eq(personId).forUpdate().findOne() ?: return false

    val directoryGroups = QDbDirectoryGroupMember().select(QDbDirectoryGroupMember.Alias.directoryGroup.id)
      .person.id.eq(personId).findList().map { it.directoryGroup.id }

    val provided = if (directoryGroups.isEmpty()) mapOf() else
      QDbScimGroupMapping().directoryGroup.id.`in`(directoryGroups)
        .group.whenArchived.isNull
        .group.fetch()
        .findList()
        .map { it.group }
        .filter { group ->
          val switch = switchNeeded(group) ?: return@filter true
          val orgId = group.owningOrganization?.id ?: group.owningPortfolio?.organization?.id ?: return@filter false
          val (superuser, portfolioAdmin) = switches.getOrPut(orgId) { ScimSwitches.stored(orgId) }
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
    val linked = links.map { it.group.id }.toSet()

    val superuserChanges = mutableMapOf<UUID, SuperuserChanges>()

    links.filter { !it.isManual && !provided.containsKey(it.group.id) }.forEach { link ->
      QDbGroupMember().person.id.eq(personId).group.id.eq(link.group.id).delete()
      log.info("scim: person {} left group {} as no directory group puts them there", personId, link.group.id)
      if (isSuperuserGroup(link.group)) {
        superuserChanges.getOrPut(link.group.owningOrganization.id) { SuperuserChanges(link.group.owningOrganization) }
          .removedSuperusers.add(personId)
      }
    }

    provided.values.filter { !linked.contains(it.id) }.forEach { group ->
      val member = DbGroupMember(DbGroupMemberKey(personId, group.id))
      member.isManual = false
      member.save()
      log.info("scim: person {} joined group {} through a directory group", personId, group.id)
      if (isSuperuserGroup(group)) {
        superuserChanges.getOrPut(group.owningOrganization.id) { SuperuserChanges(group.owningOrganization) }
          .addedSuperuserPersonIds.add(personId)
      }
    }

    superuserChanges.values.forEach { groups.updateSuperusersFromPortfolioGroups(it) }
    return superuserChanges.isNotEmpty()
  }
}
