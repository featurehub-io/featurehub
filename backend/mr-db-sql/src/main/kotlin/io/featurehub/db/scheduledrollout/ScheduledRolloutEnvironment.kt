package io.featurehub.db.scheduledrollout

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.DB
import io.ebean.TxScope
import io.ebean.annotation.Platform
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.utils.FallbackPropertyConfig
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * What a host of several organisations has to say about each. Points are run outside any request, so nothing else has
 * said which organisation the work is for.
 */
interface ScheduledRolloutOrganisations {
  /** runs [work], on this thread, as that organisation */
  fun <T> within(organisationId: UUID, work: () -> T): T

  /** the points of an organisation that isn't active apply nothing, and cancel their scheduled rollout */
  fun isOrganisationActive(organisationId: UUID): Boolean

  /** whether someone who isn't archived may still act in the organisation */
  fun isPersonActive(person: DbPerson, organisationId: UUID): Boolean

  /** every organisation there is, for what has to look at each in turn */
  fun organisationIds(): List<UUID>

  /** whether an organisation's own setting says how often to look for points to run */
  val organisationSetsPollInterval: Boolean
}

class SingleOrganisation : ScheduledRolloutOrganisations {
  override fun <T> within(organisationId: UUID, work: () -> T): T = work()
  override fun isOrganisationActive(organisationId: UUID) = true
  override fun isPersonActive(person: DbPerson, organisationId: UUID) = true
  override fun organisationIds(): List<UUID> = QDbOrganization().findIds()
  override val organisationSetsPollInterval = true
}

/** The time. Every server has to agree what is due, so it is the database's. */
interface ScheduledRolloutClock {
  fun now(): Instant
}

class DatabaseClock : ScheduledRolloutClock {
  // as a number of seconds, so that neither side's time zone comes into it
  private val sql: String by lazy {
    when (DB.getDefault().platform().base()) {
      Platform.POSTGRES -> "select extract(epoch from clock_timestamp()) as t"
      Platform.MYSQL, Platform.MARIADB -> "select unix_timestamp(sysdate(3)) as t"
      Platform.ORACLE -> "select (cast(sys_extract_utc(systimestamp) as date) - date '1970-01-01') * 86400 as t from dual"
      else -> "select extract(epoch from current_timestamp) as t"
    }
  }

  override fun now(): Instant {
    val seconds: BigDecimal = DB.sqlQuery(sql).findOne()?.getBigDecimal("t") ?: return Instant.now()
    return Instant.ofEpochMilli(seconds.movePointRight(3).toLong())
  }
}

class ScheduledRolloutSettings {
  /** whether this server runs points. Every server can still be asked to change a scheduled rollout. */
  @ConfigKey("mr.scheduled-rollout.enabled")
  var enabled: Boolean? = true

  /** how many points this server runs at once */
  @ConfigKey("mr.scheduled-rollout.pool-size")
  var poolSize: Int? = 4

  /** a server that hasn't been heard from for this long, part way through a point, has stopped, and another finishes it */
  @ConfigKey("mr.scheduled-rollout.claim-timeout-seconds")
  var claimTimeoutSeconds: Long? = 60

  @ConfigKey("mr.scheduled-rollout.batch-size")
  var batchSize: Int? = 50

  @ConfigKey("mr.scheduled-rollout.max-per-org-per-poll")
  var maxPerOrganisation: Int? = 10

  /** a point that starts later than this after its time was missed */
  @ConfigKey("mr.scheduled-rollout.missed-grace-seconds")
  var missedGraceSeconds: Long? = 180

  /** 0 or less never archives them */
  @ConfigKey("mr.scheduled-rollout.archive-after-days")
  var archiveAfterDays: Long? = 7

  /** 0 or less never archives them */
  @ConfigKey("mr.scheduled-rollout.archive-drafts-after-days")
  var archiveDraftsAfterDays: Long? = 90

  @ConfigKey("mr.scheduled-rollout.max-feature-values")
  var maxFeatureValues: Int? = 50

  @ConfigKey("mr.scheduled-rollout.max-targets")
  var maxTargets: Int? = 200

  @ConfigKey("mr.scheduled-rollout.max-points")
  var maxPoints: Int? = 100

  init {
    DeclaredConfigResolver.resolve(this)
  }

  val claimTimeout: Duration get() = Duration.ofSeconds((claimTimeoutSeconds ?: 60).coerceAtLeast(1))

  /** the shortest time there may be between looks for something to do, which whoever runs the servers can set */
  val shortestPollSeconds: Int = ScheduledRolloutConfig.floor(FallbackPropertyConfig.getConfig(ScheduledRolloutConfig.FLOOR_PROPERTY))

  /** at least twice the shortest poll, so a point that is only found late is never one that was missed */
  val missedGrace: Duration get() = Duration.ofSeconds((missedGraceSeconds ?: 180).coerceAtLeast(shortestPollSeconds * 2L))

  /** the longest time there may be between looks: half the grace, which leaves the rest for a point to wait its turn */
  val longestPollSeconds: Int get() = (missedGrace.seconds / 2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

/** Runs [work] in a transaction of its own, which commits unless it throws. */
internal fun <T> inTransaction(work: () -> T): T =
  DB.beginTransaction(TxScope.requiresNew()).use { txn ->
    val result = work()
    txn.commit()
    result
  }
