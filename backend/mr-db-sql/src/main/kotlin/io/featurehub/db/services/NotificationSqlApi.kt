package io.featurehub.db.services

import io.ebean.DataIntegrityException
import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.NotificationApi
import io.featurehub.db.model.DbJobLease
import io.featurehub.db.model.DbNotification
import io.featurehub.db.model.DbNotificationRead
import io.featurehub.db.model.DbNotificationReadKey
import io.featurehub.db.model.DbPersonalAccessToken
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbJobLease
import io.featurehub.db.model.query.QDbNotification
import io.featurehub.db.model.query.QDbNotificationRead
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.db.model.query.QDbPortfolio
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.metrics.MetricsCollector
import io.featurehub.mr.model.Notification
import io.featurehub.mr.model.NotificationAudience
import io.featurehub.mr.model.NotificationSeverity
import io.featurehub.mr.model.PersonType
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.*

/**
 * Notifications, and the producer that warns about personal access tokens about to expire (see NotificationApi).
 */
open class NotificationSqlApi @Inject constructor(
  private val conversions: Conversions,
) : NotificationApi {
  var clock: Clock = Clock.systemUTC()
  /** the most portfolios in one IN list of a visibility query (Oracle allows 1000); a field so tests can lower it */
  var portfolioBatch = MAX_BATCH

  companion object {
    private val log: Logger = LoggerFactory.getLogger(NotificationSqlApi::class.java)
    private val writeFailures = MetricsCollector.counter(
      "mr_notification_write_failures", "Notifications that could not be written"
    )

    const val SUBJECT_PAT = "PAT"
    /** in a notice about an admin service account's token: the one portfolio the account is in */
    const val ACCOUNT_PORTFOLIO_ID = "accountPortfolioId"
    const val TOKEN_EXPIRING = "token.expiring"
    const val TOKEN_EXPIRED = "token.expired"
    const val SUBJECT_STRATEGY = "STRATEGY"
    /** a strategy was disabled as a rule of it has a regular expression too slow to check (UnsafeRegexStrategies) */
    const val STRATEGY_UNSAFE_REGEX_DISABLED = "strategy.unsafe-regex-disabled"

    /**
     * a token is first warned about this many days before it expires, and again at the second threshold. A threshold
     * the token was created within is skipped: its owner chose that lifetime, and a token made with the default
     * lifetime (30 days) would otherwise be "expiring" from the moment it exists
     */
    val expiryThresholds = listOf(30L, 7L)

    /** the threshold [token] is within now, leaving out those it was created within, or null when there is none */
    fun thresholdOf(token: DbPersonalAccessToken, now: Instant): Long? {
      val daysLeft = Duration.between(now, token.whenExpires)
      val lifetime = token.whenCreated?.let { Duration.between(it, token.whenExpires) }
      return expiryThresholds
        .filter { daysLeft <= Duration.ofDays(it) && (lifetime == null || lifetime > Duration.ofDays(it)) }
        .minOrNull()
    }

    /** a token.expired notification is only written for a token that expired this recently */
    val expiredWindow: Duration = Duration.ofDays(7)

    /** the most bytes a notice's params may take as JSON: Oracle's column is varchar2(2000), which counts bytes */
    const val MAX_PARAMS_BYTES = 2000

    /**
     * [params] as they are, or with the longest values cut short (ending in `…`) if they are more than there is room for:
     * names and rules can be of any length, and a notice that can't be written would undo the change it is about. Ids
     * are never cut, as cutting the longest values down to their length leaves plenty of room.
     */
    fun fitParams(params: Map<String, String>): Map<String, String> {
      var most = MAX_PARAMS_BYTES
      var fitted = params
      while (jsonBytes(fitted) > MAX_PARAMS_BYTES && most - 20 >= LONGEST_ID) {
        most -= 20
        fitted = params.mapValues { (_, value) -> cut(value, most) }
      }
      return fitted
    }

    /** a UUID is 36 characters, and its quotes */
    private const val LONGEST_ID = 38

    private fun jsonBytes(value: Any): Int = CacheJsonMapper.mapper.writeValueAsBytes(value).size

    private fun cut(value: String, most: Int): String {
      if (jsonBytes(value) <= most) return value
      // by whole characters, so that an emoji isn't cut in half
      val ends = value.codePoints().toArray().runningFold(0) { end, c -> end + Character.charCount(c) }
      val at = ends.binarySearch { end -> if (jsonBytes(value.substring(0, end) + "…") <= most) -1 else 1 }
      return value.substring(0, ends[maxOf(0, -at - 2)]) + "…"
    }

    /** the most ids in one IN list: Oracle allows 1000 */
    const val MAX_BATCH = 1000

    /**
     * Resolves the open notifications about tokens that no longer need attention: revoked, deleted, or owned by an
     * archived person, and (for the expiring ones) expired longer ago than [expiredWindow]. A token that has expired
     * more recently keeps its expiring notice until the producer has written the expired one that replaces it.
     * Called where tokens are revoked, so it happens in the same transaction, and by the producer as a backstop.
     */
    fun resolveStaleTokenNotifications(now: Instant) {
      val stillExpiring = QDbPersonalAccessToken().select(QDbPersonalAccessToken.Alias.id)
        .whenRevoked.isNull.whenExpires.gt(now.minus(expiredWindow)).person.whenArchived.isNull
      QDbNotification().subjectType.eq(SUBJECT_PAT).code.eq(TOKEN_EXPIRING).whenResolved.isNull
        .subjectId.notIn(stillExpiring.query())
        .asUpdate().set("whenResolved", now).update()

      val notRevoked = QDbPersonalAccessToken().select(QDbPersonalAccessToken.Alias.id)
        .whenRevoked.isNull.person.whenArchived.isNull
      QDbNotification().subjectType.eq(SUBJECT_PAT).code.eq(TOKEN_EXPIRED).whenResolved.isNull
        .subjectId.notIn(notRevoked.query())
        .asUpdate().set("whenResolved", now).update()
    }

    fun resolveTokenNotifications(tokenIds: Collection<UUID>, now: Instant) {
      tokenIds.chunked(MAX_BATCH).forEach { ids ->
        QDbNotification().subjectType.eq(SUBJECT_PAT).whenResolved.isNull.subjectId.`in`(ids)
          .asUpdate().set("whenResolved", now).update()
      }
    }

    /**
     * @param organisationId only the person's tokens of this organisation, as when only those were revoked: a
     * notification resolved here is never written again, so one about a token still in use must stay open
     */
    fun resolveTokenNotificationsOf(personId: UUID, now: Instant, organisationId: UUID? = null) {
      var tokens = QDbPersonalAccessToken().select(QDbPersonalAccessToken.Alias.id).person.id.eq(personId)
      if (organisationId != null) {
        tokens = tokens.organization.id.eq(organisationId)
      }
      QDbNotification().subjectType.eq(SUBJECT_PAT).whenResolved.isNull.subjectId.`in`(tokens.query())
        .asUpdate().set("whenResolved", now).update()
    }
  }

  private data class Audiences(val superadmin: Boolean, val adminPortfolios: List<UUID>)

  /**
   * the admin groups the person is in, of this organisation only: a person can belong to several. An admin service
   * account is in none as far as notifications go, even when it is in an admin group: the notices about it go to the
   * people who look after it, and it would otherwise read those about every other account in its portfolio
   */
  private fun audiencesOf(personId: UUID, orgId: UUID = conversions.organizationId()): Audiences {
    if (QDbPerson().id.eq(personId).personType.eq(PersonType.SERVICEACCOUNT).exists()) {
      return Audiences(false, emptyList())
    }
    val superadmin = QDbGroup().whenArchived.isNull.adminGroup.isTrue.owningPortfolio.isNull
      .owningOrganization.id.eq(orgId).groupMembers.person.id.eq(personId).exists()
    val portfolios = QDbGroup().select(QDbGroup.Alias.owningPortfolio.id)
      .whenArchived.isNull.adminGroup.isTrue.owningPortfolio.organization.id.eq(orgId)
      .groupMembers.person.id.eq(personId)
      .findList().mapNotNull { it.owningPortfolio?.id }.distinct()
    return Audiences(superadmin, portfolios)
  }

  /**
   * The open notifications addressed to a person: their own, the superadmins' if they are one, and otherwise their
   * portfolios' admins'. A superadmin doesn't get the portfolio ones as well: every notification addressed to a
   * portfolio's admins is also addressed to the superadmins, so they would see it twice.
   */
  private fun visibleTo(personId: UUID): QDbNotification {
    val audiences = audiencesOf(personId)
    val query = QDbNotification().organization.id.eq(conversions.organizationId()).whenResolved.isNull

    query.or()
      .and().audience.eq(NotificationAudience.PERSON.name).person.id.eq(personId).endAnd()

    if (audiences.superadmin) {
      query.audience.eq(NotificationAudience.SUPERADMIN.name)
    } else if (audiences.adminPortfolios.isNotEmpty()) {
      // every portfolio they administer, in IN lists of a size every database takes
      query.and().audience.eq(NotificationAudience.PORTFOLIO_ADMIN.name).or()
      audiences.adminPortfolios.chunked(portfolioBatch).forEach { portfolios -> query.portfolio.id.`in`(portfolios) }
      query.endOr().endAnd()
    }

    return query.endOr()
  }

  override fun list(personId: UUID): List<Notification> {
    val notifications = visibleTo(personId).orderBy().whenCreated.desc().findList()
    val reads = readState(personId, notifications.map { it.id })

    return notifications
      .filter { reads[it.id]?.whenDismissed == null }
      .map { toApi(it, reads[it.id]?.whenRead != null) }
  }

  override fun unreadCount(personId: UUID): Int {
    val ids = visibleTo(personId).select(QDbNotification.Alias.id).findIds<UUID>()
    val reads = readState(personId, ids)
    return ids.count { id -> reads[id].let { it == null || (it.whenRead == null && it.whenDismissed == null) } }
  }

  private fun readState(personId: UUID, ids: List<UUID>): Map<UUID, DbNotificationRead> =
    ids.chunked(MAX_BATCH).flatMap { chunk ->
      QDbNotificationRead().id.personId.eq(personId).id.notificationId.`in`(chunk).findList()
    }.associateBy { it.id.notificationId }

  override fun markRead(personId: UUID, notificationId: UUID): Boolean =
    updateReadState(personId, notificationId) { it.whenRead = it.whenRead ?: clock.instant() }

  override fun dismiss(personId: UUID, notificationId: UUID): Boolean =
    updateReadState(personId, notificationId) {
      val now = clock.instant()
      it.whenRead = it.whenRead ?: now
      it.whenDismissed = it.whenDismissed ?: now
    }

  /** whether [personId] may see the notification: it is open and addressed to them */
  protected open fun isVisible(personId: UUID, notificationId: UUID): Boolean =
    visibleTo(personId).id.eq(notificationId).exists()

  private fun updateReadState(personId: UUID, notificationId: UUID, change: (DbNotificationRead) -> Unit): Boolean {
    if (!isVisible(personId, notificationId)) return false

    val key = DbNotificationReadKey(notificationId, personId)
    val existing = QDbNotificationRead().id.eq(key).findOne()
    if (existing != null) {
      change(existing)
      existing.update()
      return true
    }

    val read = DbNotificationRead(key)
    change(read)
    try {
      read.insert()
    } catch (e: DuplicateKeyException) {
      // the same person marked it twice at once: the other request's row is there now
      QDbNotificationRead().id.eq(key).findOne()?.let { change(it); it.update() }
    } catch (e: DataIntegrityException) {
      // the notification was deleted (resolved long enough ago) since it was found: it is gone, as if never there
      return false
    }
    return true
  }

  override fun resolveForTokens(tokenIds: Collection<UUID>) {
    resolveTokenNotifications(tokenIds, clock.instant())
  }

  override fun resolveForTokensOf(personId: UUID) {
    resolveTokenNotificationsOf(personId, clock.instant())
  }

  /**
   * [accountPortfolioId]: the portfolio an admin service account is in, when it is in only one, where its token is reset.
   * It goes in the notice's params, as a superadmin's notice has no portfolio of its own to open the account in.
   */
  private data class Recipient(
    val audience: NotificationAudience, val personId: UUID?, val portfolioId: UUID?, val accountPortfolioId: UUID? = null
  ) {
    val target: String get() = (personId ?: portfolioId)?.toString() ?: "organisation"
  }

  /**
   * Who is told about a token: its owner, or for an admin service account the superadmins, and the admins of its
   * portfolio when all of its groups are in that one portfolio (they are the people who may rotate it). The account
   * itself never reads notifications, even from an admin group it is in (see [audiencesOf]).
   */
  private fun recipients(token: DbPersonalAccessToken): List<Recipient> {
    val owner = token.person
    if (owner.personType != PersonType.SERVICEACCOUNT) {
      return listOf(Recipient(NotificationAudience.PERSON, owner.id, null))
    }

    val groups = QDbGroup().whenArchived.isNull.groupMembers.person.id.eq(owner.id)
      .owningPortfolio.fetch(QDbPortfolio.Alias.id)
      .findList()
    val portfolios = groups.map { it.owningPortfolio?.id }.distinct()
    val only = portfolios.singleOrNull()
    val recipients = mutableListOf(Recipient(NotificationAudience.SUPERADMIN, null, null, only))
    if (only != null) {
      recipients.add(Recipient(NotificationAudience.PORTFOLIO_ADMIN, null, only, only))
    }
    return recipients
  }

  override fun produceTokenExpiryNotifications(now: Instant): Int {
    resolveStaleTokenNotifications(now)
    reconcileRecipientsOfOpenNotices()

    var written = 0
    val furthest = now.plus(Duration.ofDays(expiryThresholds.max()))

    QDbPersonalAccessToken()
      .whenRevoked.isNull.whenExpires.gt(now).whenExpires.le(furthest).person.whenArchived.isNull
      .person.fetch().organization.fetch(QDbOrganization.Alias.id)
      .findEach { token ->
        val threshold = thresholdOf(token, now) ?: return@findEach
        val severity = if (threshold == expiryThresholds.min()) NotificationSeverity.WARNING else NotificationSeverity.INFO

        val recipients = recipients(token)
        reconcileRecipients(token, recipients)
        val replaced = mutableListOf<String>()
        recipients.forEach { recipient ->
          val outcome = write(token, recipient, TOKEN_EXPIRING, severity, "$TOKEN_EXPIRING:${token.id}:$threshold", threshold)
          if (outcome == Written.NEW) written++

          // the recipient's earlier notice is replaced by this one, so the token isn't listed twice. Only once the
          // replacement is there: if it couldn't be written, the earlier one stays until a later run writes it
          if (outcome != Written.FAILED) {
            expiryThresholds.filter { it > threshold }
              .forEach { earlier -> replaced.add(dedupeKey("$TOKEN_EXPIRING:${token.id}:$earlier", recipient)) }
          }
        }
        resolveOpen(replaced, now)
      }

    QDbPersonalAccessToken()
      .whenRevoked.isNull.whenExpires.le(now).whenExpires.gt(now.minus(expiredWindow)).person.whenArchived.isNull
      .person.fetch().organization.fetch(QDbOrganization.Alias.id)
      .findEach { token ->
        val recipients = recipients(token)
        reconcileRecipients(token, recipients)
        val replaced = mutableListOf<String>()
        recipients.forEach { recipient ->
          val outcome = write(token, recipient, TOKEN_EXPIRED, NotificationSeverity.WARNING, "$TOKEN_EXPIRED:${token.id}", null)
          if (outcome == Written.NEW) written++

          // the expiring notice is replaced by this one, once it is there (see resolveStaleTokenNotifications)
          if (outcome != Written.FAILED) {
            expiryThresholds.forEach { threshold ->
              replaced.add(dedupeKey("$TOKEN_EXPIRING:${token.id}:$threshold", recipient))
            }
          }
        }
        resolveOpen(replaced, now)
      }

    return written
  }

  /** resolves, in one update, the open expiring notices with these dedupe keys (ones that have been replaced) */
  private fun resolveOpen(dedupeKeys: List<String>, now: Instant) {
    dedupeKeys.chunked(MAX_BATCH).forEach { keys ->
      QDbNotification().code.eq(TOKEN_EXPIRING).whenResolved.isNull.dedupeKey.`in`(keys)
        .asUpdate().set("whenResolved", now).update()
    }
  }

  /**
   * Removes the token's notices to the admins of a portfolio that is no longer one of its [recipients], as when an
   * admin service account moves to another portfolio: those admins can't rotate its token any more. They are removed
   * rather than resolved, because a resolved notice is never written again: if the account moves back, its admins are
   * told again. Only an admin service account's token has such notices.
   */
  private fun removeFormerRecipients(token: DbPersonalAccessToken, recipients: List<Recipient>) {
    if (token.person.personType != PersonType.SERVICEACCOUNT) return

    val portfolios = recipients.mapNotNull { it.portfolioId }
    var former = QDbNotification().select(QDbNotification.Alias.id).subjectType.eq(SUBJECT_PAT).subjectId.eq(token.id)
      .audience.eq(NotificationAudience.PORTFOLIO_ADMIN.name)
    if (portfolios.isNotEmpty()) former = former.portfolio.id.notIn(portfolios)
    val ids = former.findIds<UUID>()
    ids.chunked(MAX_BATCH).forEach { deleteWithReads(it) }
  }

  /**
   * The open admin notices of every token, not only of those the producer writes for now: a token.expired notice stays
   * open past [expiredWindow] while its token is neither revoked nor its owner archived, so an account that moves
   * portfolio after that would otherwise leave its former admins seeing it, and the superadmins' notice pointing there.
   */
  private fun reconcileRecipientsOfOpenNotices() {
    val withOpenNotices = QDbNotification().select(QDbNotification.Alias.subjectId).subjectType.eq(SUBJECT_PAT)
      .audience.`in`(NotificationAudience.PORTFOLIO_ADMIN.name, NotificationAudience.SUPERADMIN.name).whenResolved.isNull
    QDbPersonalAccessToken().id.`in`(withOpenNotices.query()).person.fetch()
      .findEach { token -> reconcileRecipients(token, recipients(token)) }
  }

  /** brings the token's open notices in line with who should be told now, and where its account is */
  private fun reconcileRecipients(token: DbPersonalAccessToken, recipients: List<Recipient>) {
    removeFormerRecipients(token, recipients)
    refreshAccountPortfolio(token, recipients)
  }

  /**
   * Points the superadmins' open notices about an admin service account's token at the portfolio the account is in
   * now, or at none when it isn't in exactly one. A notice already written isn't written again, so without this it
   * would keep the portfolio the account was in when it was written. Who has read it is kept apart, so it stays read.
   */
  private fun refreshAccountPortfolio(token: DbPersonalAccessToken, recipients: List<Recipient>) {
    if (token.person.personType != PersonType.SERVICEACCOUNT) return

    val current = recipients.firstOrNull { it.audience == NotificationAudience.SUPERADMIN }?.accountPortfolioId?.toString()
    QDbNotification().subjectType.eq(SUBJECT_PAT).subjectId.eq(token.id)
      .audience.eq(NotificationAudience.SUPERADMIN.name).whenResolved.isNull
      .findList()
      .filter { it.params?.get(ACCOUNT_PORTFOLIO_ID) != current }
      .forEach { notice ->
        notice.params = (notice.params ?: mapOf()).toMutableMap().apply {
          if (current == null) remove(ACCOUNT_PORTFOLIO_ID) else put(ACCOUNT_PORTFOLIO_ID, current)
        }
        notice.update()
      }
  }

  /** the token was revoked after the producer read it, so its notice isn't written */
  private class TokenRevoked : RuntimeException("token revoked")

  /** a later threshold's notice was written after the producer chose this one, so this one isn't written */
  private class Superseded : RuntimeException("superseded by a later threshold")

  private enum class Written { NEW, ALREADY_THERE, FAILED, REVOKED, SUPERSEDED }

  private fun dedupeKey(keyPrefix: String, recipient: Recipient) = "$keyPrefix:${recipient.audience.name}:${recipient.target}"

  override fun notifyPersonAndAdmins(
    organizationId: UUID, portfolioId: UUID, personId: UUID?, code: String, severity: NotificationSeverity,
    subjectType: String, subjectId: UUID, keyPrefix: String, params: Map<String, String>
  ): Int {
    val organization = QDbOrganization().id.eq(organizationId).findOne() ?: return 0
    val portfolio = QDbPortfolio().id.eq(portfolioId).findOne() ?: return 0
    val person = personId?.let { QDbPerson().id.eq(it).whenArchived.isNull.findOne() }
      ?.takeIf { it.personType != PersonType.SERVICEACCOUNT }
      // one who has left the portfolio isn't told about what is in it
      ?.takeIf { p ->
        QDbGroup().whenArchived.isNull.owningPortfolio.id.eq(portfolioId).groupMembers.person.id.eq(p.id).exists()
      }
      // a superadmin, or an admin of the portfolio, reads the admins' notice (see visibleTo), so isn't sent one as well
      ?.takeIf { p -> audiencesOf(p.id, organizationId).let { !it.superadmin && portfolioId !in it.adminPortfolios } }

    // a superadmin doesn't read a notice addressed to a portfolio's admins (see visibleTo), so is sent one of their own
    val recipients = listOfNotNull(
      person?.let { Recipient(NotificationAudience.PERSON, it.id, null) },
      Recipient(NotificationAudience.PORTFOLIO_ADMIN, null, portfolio.id),
      Recipient(NotificationAudience.SUPERADMIN, null, null),
    )

    return recipients.count { recipient ->
      val dedupeKey = dedupeKey(keyPrefix, recipient)
      if (QDbNotification().dedupeKey.eq(dedupeKey).exists()) return@count false

      DbNotification().apply {
        this.organization = organization
        audience = recipient.audience.name
        this.person = if (recipient.personId != null) person else null
        this.portfolio = if (recipient.portfolioId != null) portfolio else null
        this.code = code
        this.severity = severity.name
        this.subjectType = subjectType
        this.subjectId = subjectId
        this.params = fitParams(params)
        this.dedupeKey = dedupeKey
      }.insert()
      true
    }
  }

  private fun write(
    token: DbPersonalAccessToken,
    recipient: Recipient,
    code: String,
    severity: NotificationSeverity,
    keyPrefix: String,
    threshold: Long?
  ): Written {
    val dedupeKey = dedupeKey(keyPrefix, recipient)
    if (QDbNotification().dedupeKey.eq(dedupeKey).exists()) return Written.ALREADY_THERE

    val params = mutableMapOf(
      "tokenName" to token.name,
      "tokenHint" to token.tokenHint,
      "expiresAt" to token.whenExpires.atOffset(ZoneOffset.UTC).toString(),
      "ownerId" to token.person.id.toString(),
      "ownerName" to (token.person.name ?: token.person.email ?: ""),
      "ownerType" to (token.person.personType ?: PersonType.PERSON).name,
    )
    threshold?.let { params["thresholdDays"] = it.toString() }
    recipient.accountPortfolioId?.let { params[ACCOUNT_PORTFOLIO_ID] = it.toString() }

    val notification = DbNotification().apply {
      organization = token.organization
      audience = recipient.audience.name
      person = recipient.personId?.let { QDbPerson().id.eq(it).findOne() }
      portfolio = recipient.portfolioId?.let { QDbPortfolio().id.eq(it).findOne() }
      this.code = code
      this.severity = severity.name
      subjectType = SUBJECT_PAT
      subjectId = token.id
      this.params = fitParams(params)
      this.dedupeKey = dedupeKey
    }

    return try {
      insertAlone(notification)
      Written.NEW
    } catch (e: TokenRevoked) {
      Written.REVOKED
    } catch (e: Superseded) {
      Written.SUPERSEDED
    } catch (e: DuplicateKeyException) {
      // another run wrote it first; its own transaction failed, so nothing else is lost
      Written.ALREADY_THERE
    } catch (e: Exception) {
      writeFailures.inc()
      log.error("notification: could not write {}", dedupeKey, e)
      Written.FAILED
    }
  }

  /**
   * Each notification is written in its own transaction: on PostgreSQL a duplicate key aborts the whole transaction, so
   * one already-written notification would otherwise lose every later one.
   *
   * The organisation's row is locked first, as resetting an admin service account's token does, before its tokens': the
   * insert needs the organisation's row too (its foreign key), so taking the token's first could deadlock with a reset.
   *
   * Its token's row is locked next, and must still not be revoked: revoking it updates that row and then resolves its
   * notices in the same transaction, so a revoke either commits first and is seen here, or waits for this insert and
   * then resolves the notice it wrote. Otherwise a revoke between the producer reading the token and this write would
   * leave an open notice about a revoked token.
   *
   * Its owner must still not be archived either: archiving doesn't revoke a token that has already expired, it only
   * resolves the notices. The owner's row isn't locked for this (archiving locks it before the tokens, so locking it
   * here would risk a deadlock), so this narrows the window rather than closing it; the next run resolves any notice
   * that slips in.
   *
   * An expiring notice isn't written if the same recipient already has an open one that replaces it: one for a later
   * (smaller) threshold of the same token, or its expired notice. A run that chose the 30-day notice and only writes it
   * after another run has written the 7-day one (and resolved the 30-day ones there were, none yet) would otherwise
   * leave both open, as would a 7-day notice written after the expired one. The token's lock orders the two writes, so
   * one of them always sees the other.
   *
   * On MySQL and MariaDB the insert itself still takes a shared lock on the owner's row, to check the foreign key of a
   * notice addressed to them. Archiving the owner at that moment can then deadlock with it, and the database rolls one
   * of the two back: usually this insert, which the next run tries again, but it can be the archiving. On PostgreSQL
   * the foreign key's lock doesn't conflict with archiving's update.
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  protected open fun insertAlone(notification: DbNotification) {
    ScimSwitches.lock(notification.organization.id)
    QDbPersonalAccessToken().select(QDbPersonalAccessToken.Alias.id).id.eq(notification.subjectId).whenRevoked.isNull
      .forUpdate().findOne() ?: throw TokenRevoked()
    if (!QDbPersonalAccessToken().id.eq(notification.subjectId).person.whenArchived.isNull.exists()) throw TokenRevoked()
    val replacing = replacingKeys(notification)
    if (replacing.isNotEmpty() && QDbNotification().dedupeKey.`in`(replacing).whenResolved.isNull.exists()) throw Superseded()
    notification.insert()
  }

  /**
   * the dedupe keys of the same recipient's notices that replace this expiring one: those for the token's later
   * (smaller) expiry thresholds, and its expired notice
   */
  private fun replacingKeys(notification: DbNotification): List<String> {
    if (notification.code != TOKEN_EXPIRING) return listOf()
    val threshold = notification.params?.get("thresholdDays")?.toLongOrNull() ?: return listOf()
    val prefix = "$TOKEN_EXPIRING:${notification.subjectId}:$threshold:"
    val key = notification.dedupeKey ?: return listOf()
    if (!key.startsWith(prefix)) return listOf()
    val recipient = key.removePrefix(prefix)
    return expiryThresholds.filter { it < threshold }.map { "$TOKEN_EXPIRING:${notification.subjectId}:$it:$recipient" } +
      "$TOKEN_EXPIRED:${notification.subjectId}:$recipient"
  }

  /** deletes these notifications and who has read them, together, so neither is left without the other */
  @Transactional
  protected open fun deleteWithReads(ids: Collection<UUID>): Int {
    QDbNotificationRead().id.notificationId.`in`(ids).delete()
    return QDbNotification().id.`in`(ids).delete()
  }

  override fun deleteResolvedBefore(before: Instant, limit: Int): Int {
    // an expired notice is kept while its token could still get one (it is the record that it was written): one
    // resolved early, as when an admin service account's token is reset, would otherwise be written again
    val ids = QDbNotification().select(QDbNotification.Alias.id).whenResolved.lt(before)
      .or().code.ne(TOKEN_EXPIRED).whenCreated.lt(clock.instant().minus(expiredWindow)).endOr()
      .setMaxRows(limit.coerceIn(1, MAX_BATCH)).findIds<UUID>()
    if (ids.isEmpty()) return 0

    return deleteWithReads(ids)
  }

  override fun takeLease(jobName: String, holder: String, now: Instant, until: Instant): Boolean {
    val renewed = QDbJobLease().jobName.eq(jobName)
      .or().leaseUntil.lt(now).holder.eq(holder).endOr()
      .asUpdate().set("holder", holder).set("leaseUntil", until).update()
    if (renewed > 0) return true
    if (QDbJobLease().jobName.eq(jobName).exists()) return false

    return try {
      DbJobLease(jobName, holder, until).insert()
      true
    } catch (e: DuplicateKeyException) {
      false
    }
  }

  override fun releaseLease(jobName: String, holder: String, now: Instant) {
    // takeLease wants a lease that ended before its own now, so another server can take it in the same instant
    QDbJobLease().jobName.eq(jobName).holder.eq(holder).leaseUntil.ge(now)
      .asUpdate().set("leaseUntil", now.minusMillis(1)).update()
  }

  private fun toApi(notification: DbNotification, read: Boolean): Notification {
    val result = Notification()
      .id(notification.id)
      .code(notification.code)
      .severity(NotificationSeverity.fromValue(notification.severity) ?: NotificationSeverity.INFO)
      .audience(NotificationAudience.fromValue(notification.audience) ?: NotificationAudience.PERSON)
    notification.portfolio?.id?.let { result.portfolioId(it) }
    return result
      .subjectType(notification.subjectType)
      .subjectId(notification.subjectId)
      .params(notification.params ?: mapOf())
      .whenCreated(notification.whenCreated.atOffset(ZoneOffset.UTC))
      .read(read)
  }
}
