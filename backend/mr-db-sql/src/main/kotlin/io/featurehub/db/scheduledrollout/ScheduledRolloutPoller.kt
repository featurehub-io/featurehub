package io.featurehub.db.scheduledrollout

import io.featurehub.db.model.DbScheduledRolloutTick
import io.featurehub.db.model.query.QDbScheduledRolloutTick
import io.featurehub.lifecycle.LifecycleShutdown
import io.featurehub.lifecycle.LifecycleStarted
import io.featurehub.metrics.MetricsCollector
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Finds the points that are due, and runs them. Every server looks. A point isn't claimed until a thread is running it,
 * so one that is waiting its turn here can be run by a server that is less busy.
 *
 * This runs outside any request, so nothing says which organisation it is in. Only the points themselves are read
 * here, which say which organisation each is in, and everything else is done within that.
 */
class ScheduledRolloutPoller @Inject constructor(
  private val executor: ScheduledRolloutExecutor,
  private val maintenance: ScheduledRolloutMaintenance,
  private val config: ScheduledRolloutConfig,
  private val clock: ScheduledRolloutClock,
  private val settings: ScheduledRolloutSettings,
) : LifecycleStarted, LifecycleShutdown {
  private var scheduler: ScheduledExecutorService? = null
  private var pool: ExecutorService? = null
  private var maintainer: ExecutorService? = null
  private val lookingAfter = AtomicBoolean()
  private val submitted: MutableSet<UUID> = ConcurrentHashMap.newKeySet()
  @Volatile
  private var lookedAfter: Instant = Instant.EPOCH
  @Volatile
  private var archivedOld: Instant = Instant.EPOCH

  override fun started() {
    if (settings.enabled == false) {
      log.info("scheduled rollouts aren't run on this server")
      return
    }
    pool = Executors.newFixedThreadPool((settings.poolSize ?: 4).coerceAtLeast(1)) { Thread(it, "scheduled-rollout").apply { isDaemon = true } }
    maintainer = Executors.newSingleThreadExecutor { Thread(it, "scheduled-rollout-maintenance").apply { isDaemon = true } }
    scheduler = Executors.newSingleThreadScheduledExecutor { Thread(it, "scheduled-rollout-poll").apply { isDaemon = true } }
    next()
  }

  private fun next() {
    val seconds = try {
      config.pollSeconds()
    } catch (e: Exception) {
      log.error("unable to read how often to look for scheduled rollouts", e)
      ScheduledRolloutConfig.DEFAULT_SECONDS
    }
    val scheduler = this.scheduler ?: return
    if (scheduler.isShutdown) return
    scheduler.schedule({
      try {
        poll(pool!!)
        startLookingAfter()
      } catch (e: Exception) {
        log.error("unable to look for scheduled rollouts with something to do", e)
      } finally {
        next()
      }
    }, seconds.toLong(), TimeUnit.SECONDS)
  }

  /** gives [pool] the points that are due */
  fun poll(pool: Executor) {
    val now = clock.now()
    due(now).forEach { tick ->
      val id = tick.id
      val organisationId = tick.organizationId
      submitted.add(id)
      try {
        pool.execute {
          try {
            executor.run(id, organisationId)
          } catch (e: Exception) {
            log.error("organisation {}: point {} of a scheduled rollout failed, and will be tried again", organisationId, id, e)
          } finally {
            submitted.remove(id)
          }
        }
      } catch (e: java.util.concurrent.RejectedExecutionException) {
        submitted.remove(id) // this server is stopping
      }
    }
  }

  /**
   * The points to run now, oldest first, with no more than so many of any organisation's, so that one with a lot to do
   * doesn't hold up the others.
   */
  internal fun due(now: Instant): List<DbScheduledRolloutTick> {
    fun waiting() = QDbScheduledRolloutTick().doneAt.isNull.fireAt.le(now)
      .or().claimedAt.isNull.claimedAt.lt(now.minus(settings.claimTimeout)).endOr()

    val organisationIds: List<UUID> = waiting().select(QDbScheduledRolloutTick.Alias.organizationId).setDistinct(true)
      .findSingleAttributeList()
    val each = (settings.maxPerOrganisation ?: 10).coerceAtLeast(1)
    val waiting = organisationIds.flatMap { organisationId ->
      waiting().organizationId.eq(organisationId).orderBy().fireAt.asc().setMaxRows(each).findList()
    }.sortedBy { it.fireAt }
    oldest.set(waiting.firstOrNull()?.let { Duration.between(it.fireAt, now).seconds.toDouble() } ?: 0.0)

    val room = ((settings.batchSize ?: 50) - submitted.size).coerceAtLeast(0)
    return waiting.filter { it.id !in submitted }.take(room)
  }

  /** on a thread of its own, as there can be a lot of them, and points have to be found in time */
  private fun startLookingAfter() {
    if (!lookingAfter.compareAndSet(false, true)) return
    try {
      maintainer!!.execute {
        try {
          lookAfter()
        } catch (e: Exception) {
          log.error("unable to look after scheduled rollouts", e)
        } finally {
          lookingAfter.set(false)
        }
      }
    } catch (e: java.util.concurrent.RejectedExecutionException) {
      lookingAfter.set(false) // this server is stopping
    }
  }

  private fun lookAfter() {
    val now = clock.now()
    if (lookedAfter.isBefore(now.minus(Duration.ofMinutes(1)))) {
      lookedAfter = now
      maintenance.lookAfter(
        QDbScheduledRolloutTick().select(QDbScheduledRolloutTick.Alias.organizationId).setDistinct(true).findSingleAttributeList())
    }
    if (archivedOld.isBefore(now.minus(Duration.ofHours(1)))) {
      archivedOld = now
      maintenance.archiveOld()
    }
  }

  override fun shutdown() {
    scheduler?.shutdown()
    maintainer?.shutdown()
    pool?.let {
      it.shutdown()
      // one that doesn't finish is finished by another server
      it.awaitTermination(STOP_WAIT_SECONDS, TimeUnit.SECONDS)
    }
  }

  companion object {
    private val log = LoggerFactory.getLogger(ScheduledRolloutPoller::class.java)
    private const val STOP_WAIT_SECONDS = 10L
    private val oldest = MetricsCollector.gauge(
      "mr_scheduled_rollout_oldest_due_seconds", "How long the oldest scheduled rollout point that is due has waited")
  }
}
