package io.featurehub.db.scheduledrollout

import io.ebean.DuplicateKeyException
import io.featurehub.db.model.DbNotification
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbNotification
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbScheduledRolloutEditor
import io.featurehub.db.model.query.QDbScheduledRolloutOwnerHistory
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.mr.model.NotificationAudience
import io.featurehub.mr.model.NotificationSeverity
import io.featurehub.mr.model.PersonType
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.UUID

/**
 * Keeps the notifications about a scheduled rollout as it is: one open for each of its problems and each person who is to
 * be told, and none for a problem that is gone or a person it no longer concerns.
 *
 * It is run after whatever changed the scheduled rollout has committed, so a notification that can't be written doesn't
 * undo that. The scheduled rollout says it is due until it has been, so it isn't lost if this server stops in between.
 */
class ScheduledRolloutNotices @Inject constructor(
  private val permissions: ScheduledRolloutPermissions, private val organisations: ScheduledRolloutOrganisations
) {
  private data class Recipient(val audience: NotificationAudience, val person: DbPerson? = null, val portfolio: DbPortfolio? = null) {
    val target: String get() = "${audience.name}:${person?.id ?: portfolio?.id ?: "-"}"
  }

  private data class Notice(
    val key: String, val code: String, val severity: NotificationSeverity, val recipient: Recipient, val params: Map<String, String>
  )

  fun update(rolloutId: UUID, now: Instant) {
    val rollout = QDbScheduledRollout().id.eq(rolloutId).findOne()
      // giving its owner a permission doesn't change it, so what they were told is looked at again whenever it does something
      ?.takeIf { it.noticesDue != null || isOwnerWarned(rolloutId) } ?: return

    try {
      // nobody is left to read about one whose organisation isn't active, so all there is to do is to resolve what is open
      val active = organisations.isOrganisationActive(rollout.organizationId)
      val problems = if (rollout.archivedAt != null || !active) listOf() else problemNotices(rollout) + listOfNotNull(ownerNotice(rollout))
      val wanted = problems.associateBy { it.key }
      val existing = QDbNotification().subjectType.eq(SUBJECT).subjectId.eq(rollout.id).findList()

      existing.filter { it.whenResolved == null && it.dedupeKey !in wanted && (rollout.archivedAt != null || it.code !in events) }
        .forEach { resolve(it, now) }
      // someone it concerns again hasn't been told of what is still open
      existing.filter { it.whenResolved != null && it.dedupeKey in wanted }.forEach { resolve(it, null) }
      existing.forEach { told -> wanted[told.dedupeKey]?.takeIf { it.params != told.params }?.let { reword(told, it) } }

      val there = existing.map { it.dedupeKey }.toSet()
      (problems + if (active) eventNotices(rollout) else listOf()).filter { it.key !in there }.forEach { write(rollout, it) }

      // only if nothing more has happened to it since. This isn't a change to the scheduled rollout, so gives it no version
      QDbScheduledRollout().id.eq(rolloutId).version.eq(rollout.version).asUpdate()
        .setNull("noticesDue").setNull("noticeEvents").update()
    } catch (e: Exception) {
      log.error("scheduled rollout {}: unable to update its notifications, they will be tried again", rolloutId, e)
    }
  }

  private fun isOwnerWarned(rolloutId: UUID): Boolean = QDbNotification().subjectType.eq(SUBJECT).subjectId.eq(rolloutId)
    .code.eq("$PREFIX.$OWNER_PERMISSIONS").whenResolved.isNull.exists()

  private fun resolve(notification: DbNotification, at: Instant?) {
    QDbNotification().id.eq(notification.id).asUpdate().let { if (at == null) it.setNull("whenResolved") else it.set("whenResolved", at) }
      .update()
  }

  /** the same thing, that there is something different to say about */
  private fun reword(notification: DbNotification, notice: Notice) {
    notification.params = notice.params
    notification.save()
  }

  private fun problemNotices(rollout: DbScheduledRollout): List<Notice> {
    val recipients = problemRecipients(rollout)
    return ScheduledRollouts.problems(rollout).flatMap { problem ->
      val code = "$PREFIX.${problem.code.name.lowercase().replace('_', '-')}"
      val params = params(rollout).toMutableMap()
      problem.featureValueId?.let { fvId ->
        params["featureValueId"] = fvId.toString()
        QDbFeatureValue().id.eq(fvId).feature.fetch().findOne()?.let { params["featureKey"] = it.feature.key.take(200) }
      }
      problem.detail?.let { params["detail"] = it.take(300) }
      recipients.map { recipient ->
        Notice("$PREFIX:${rollout.id}:${problem.code.name}:${problem.targetId ?: problem.featureValueId ?: "-"}:" +
          "${problem.since.toEpochMilli()}:${recipient.target}", code, NotificationSeverity.WARNING, recipient, params)
      }
    }
  }

  /**
   * Someone who was given it is told what they couldn't do with it, and if it is going to pause, for as long as that is
   * so. Whoever gave it to them could see it beforehand, but they may not have been asked.
   */
  private fun ownerNotice(rollout: DbScheduledRollout): Notice? {
    val owner = rollout.owner
    if (!ScheduledRollouts.isLive(rollout) || owner.whenArchived != null || owner.personType == PersonType.SERVICEACCOUNT) return null
    val given = QDbScheduledRolloutOwnerHistory().rollout.id.eq(rollout.id).roleType.eq(OWNER)
      .reason.eq(TRANSFER).toPerson.id.eq(owner.id).orderBy().whenChanged.desc().setMaxRows(1).findOne() ?: return null

    val check = permissions.checkOwner(rollout, owner)
    // once it has paused, that is a problem of its own
    val problems = check.ownerProblems + if (check.willPause) check.enablerProblems else listOf()
    if (problems.isEmpty()) return null
    val recipient = Recipient(NotificationAudience.PERSON, owner)
    // that it is going to pause is news, even to someone who has read what they lack
    val what = if (check.willPause) "$OWNER_PERMISSIONS-pause" else OWNER_PERMISSIONS
    return Notice("$PREFIX:${rollout.id}:$what:${given.id}:${recipient.target}", "$PREFIX.$OWNER_PERMISSIONS",
      NotificationSeverity.WARNING, recipient, params(rollout) + mapOf(
        "willPause" to check.willPause.toString(),
        "detail" to problems.map { it.message }.distinct().joinToString("; ").take(300)
      ))
  }

  private fun eventNotices(rollout: DbScheduledRollout): List<Notice> =
    (rollout.noticeEvents ?: "").split(",").filter { it.isNotBlank() && rollout.archivedAt == null }.flatMap { event ->
      val name = event.substringBefore(":")
      listOfNotNull(rollout.owner, rollout.enabledBy).distinctBy { it.id }
        .flatMap { person ->
          when {
            person.personType == PersonType.SERVICEACCOUNT -> admins(rollout)
            permissions.canView(rollout.environment, person.id) -> listOf(Recipient(NotificationAudience.PERSON, person))
            else -> listOf()
          }
        }.distinctBy { it.target }
        .map { recipient ->
          Notice("$PREFIX:${rollout.id}:$event:${recipient.target}", "$PREFIX.$name", NotificationSeverity.INFO, recipient, params(rollout))
        }
    }

  /**
   * The people who can edit it, or have it enabled, and still have access to the environment. A service account doesn't
   * read notifications, and is looked after by the portfolio's admins, who are told of every problem anyway.
   */
  private fun problemRecipients(rollout: DbScheduledRollout): List<Recipient> {
    val editors = QDbScheduledRolloutEditor().rollout.id.eq(rollout.id).person.fetch().findList().map { it.person }
    return (listOfNotNull(rollout.owner, rollout.enabledBy) + editors).distinctBy { it.id }
      .filter { it.personType != PersonType.SERVICEACCOUNT && it.whenArchived == null }
      .filter { permissions.canView(rollout.environment, it.id) }
      .map { Recipient(NotificationAudience.PERSON, it) } + admins(rollout)
  }

  /** a superuser isn't shown what is addressed to a portfolio's admins, so what those are told they are told as well */
  private fun admins(rollout: DbScheduledRollout): List<Recipient> = listOf(
    Recipient(NotificationAudience.PORTFOLIO_ADMIN, portfolio = rollout.environment.parentApplication.portfolio),
    Recipient(NotificationAudience.SUPERADMIN)
  )

  private fun params(rollout: DbScheduledRollout): Map<String, String> = mapOf(
    "scheduledRolloutName" to rollout.name,
    "environmentId" to rollout.environment.id.toString(),
    "environmentName" to rollout.environment.name.take(200),
    "applicationId" to rollout.environment.parentApplication.id.toString(),
  )

  private fun write(rollout: DbScheduledRollout, notice: Notice) {
    val notification = DbNotification().apply {
      organization = QDbOrganization().id.eq(rollout.organizationId).findOne()!!
      audience = notice.recipient.audience.name
      person = notice.recipient.person
      portfolio = notice.recipient.portfolio
      code = notice.code
      severity = notice.severity.name
      subjectType = SUBJECT
      subjectId = rollout.id
      params = notice.params
      dedupeKey = notice.key
    }

    try {
      // each in its own transaction: on PostgreSQL a duplicate ends the transaction it is in
      inTransaction { notification.insert() }
    } catch (e: DuplicateKeyException) {
      log.debug("notification {} was written by another server", notice.key)
    }
  }

  companion object {
    private val log = LoggerFactory.getLogger(ScheduledRolloutNotices::class.java)
    const val SUBJECT = "SCHEDULED_ROLLOUT"
    private const val PREFIX = "scheduled-rollout"
    private const val OWNER_PERMISSIONS = "owner-permissions"
    /** what its owner history says of someone who was given it */
    internal const val OWNER = "OWNER"
    internal const val TRANSFER = "TRANSFER"
    private const val STARTED = "started"
    private const val COMPLETED = "completed"
    private val events = setOf("$PREFIX.$STARTED", "$PREFIX.$COMPLETED")

    /** The caller has the [rollout] locked, and saves it. One stepped back and run again tells people again. */
    internal fun started(rollout: DbScheduledRollout, now: Instant) = add(rollout, STARTED, now)
    internal fun completed(rollout: DbScheduledRollout, now: Instant) = add(rollout, COMPLETED, now)

    private fun add(rollout: DbScheduledRollout, name: String, now: Instant) {
      val events = (rollout.noticeEvents ?: "").split(",").filter { it.isNotBlank() }
      rollout.noticeEvents = (events + "$name:${rollout.generation}").distinct().takeLast(4).joinToString(",")
      rollout.noticesDue = now
    }
  }
}
