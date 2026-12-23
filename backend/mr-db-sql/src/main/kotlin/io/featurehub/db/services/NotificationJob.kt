package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.db.api.NotificationApi
import io.featurehub.lifecycle.LifecycleShutdown
import io.featurehub.lifecycle.LifecycleStarted
import io.featurehub.metrics.MetricsCollector
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit

/**
 * Writes the notifications about tokens about to expire or just expired, and deletes notifications resolved more than
 * `mr.notifications.retain-days` ago. Every MR schedules it, but a run only goes ahead on the server holding the job's
 * lease, so one server does the work at a time.
 */
class NotificationJob @Inject constructor(
  private val notificationApi: NotificationApi
) : LifecycleStarted, LifecycleShutdown {
  @ConfigKey("mr.notifications.interval-minutes")
  var intervalMinutes: Long? = 60

  /** how long a resolved notification is kept. 0 or less keeps them. */
  @ConfigKey("mr.notifications.retain-days")
  var retainDays: Int? = 30

  /** turns the token expiry notifications off */
  @ConfigKey("mr.notifications.token-expiry")
  var tokenExpiry: Boolean? = true

  var clock: Clock = Clock.systemUTC()

  /** this server, as the lease's holder */
  val holder: String = UUID.randomUUID().toString()

  private var executor: ScheduledExecutorService? = null

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(NotificationJob::class.java)
    private val failures = MetricsCollector.counter("mr_notification_job_failures", "Notification job runs that failed")
    const val LEASE = "notifications"
    private const val STOP_WAIT_SECONDS = 5L
  }

  override fun started() {
    val interval = (intervalMinutes ?: 60).coerceAtLeast(1)
    val firstRun = ThreadLocalRandom.current().nextLong(1, 6)

    executor = Executors.newSingleThreadScheduledExecutor { r ->
      Thread(r, "notifications").apply { isDaemon = true }
    }.apply {
      scheduleWithFixedDelay({ run() }, firstRun, interval, TimeUnit.MINUTES)
    }
  }

  /** @return how many notifications were written, or -1 when another server holds the lease */
  fun run(): Int {
    return try {
      val now = clock.instant()
      // the lease outlasts a run, so a slow run isn't joined by another server
      val until = now.plus(Duration.ofMinutes((intervalMinutes ?: 60).coerceAtLeast(1) * 2))
      if (!notificationApi.takeLease(LEASE, holder, now, until)) return -1

      val written = if (tokenExpiry != false) notificationApi.produceTokenExpiryNotifications(now) else 0

      val days = retainDays ?: 0
      if (days > 0) {
        val before = now.minus(Duration.ofDays(days.toLong()))
        do {
          val deleted = notificationApi.deleteResolvedBefore(before, NotificationSqlApi.MAX_BATCH)
        } while (deleted >= NotificationSqlApi.MAX_BATCH)
      }

      if (written > 0) log.info("notifications: wrote {}", written)
      written
    } catch (e: Throwable) {
      // anything thrown out of a scheduled task silently cancels every later run
      failures.inc()
      log.error("notifications: run failed", e)
      0
    }
  }

  /**
   * Gives up the lease if this server has it, so after a deploy the new servers don't wait up to two intervals for it
   * to run out. A run that doesn't stop in time keeps it, as it is still working.
   */
  override fun shutdown() {
    val stopping = executor ?: return
    executor = null
    try {
      stopping.shutdownNow()
      if (stopping.awaitTermination(STOP_WAIT_SECONDS, TimeUnit.SECONDS)) {
        notificationApi.releaseLease(LEASE, holder, clock.instant())
      }
    } catch (e: InterruptedException) {
      Thread.currentThread().interrupt()
    } catch (e: Exception) {
      // the lease then runs out by itself
      log.warn("notifications: couldn't give up the job's lease", e)
    }
  }
}
