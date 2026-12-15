package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.lifecycle.LifecycleListeners
import io.featurehub.lifecycle.LifecycleShutdown
import io.featurehub.lifecycle.LifecycleStarted
import jakarta.inject.Inject
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit

/**
 * Deletes personal access tokens that expired or were revoked more than `mr.pat.retain-days` ago. Until then they stay
 * in the lists, so people can see what happened to a token. Every MR runs it; the delete is the same whichever runs
 * first, so running it on several at once does no harm.
 */
class PersonalAccessTokenCleanup @Inject constructor(
  private val tokenApi: PersonalAccessTokenApi
) : LifecycleStarted, LifecycleShutdown {
  /** how long an expired or revoked token is kept. 0 or less turns the clean-up off. */
  @ConfigKey("mr.pat.retain-days")
  var retainDays: Int? = 90

  @ConfigKey("mr.pat.cleanup-interval-hours")
  var intervalHours: Long? = 6

  var clock: Clock = Clock.systemUTC()

  private var executor: ScheduledExecutorService? = null

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(PersonalAccessTokenCleanup::class.java)
  }

  override fun started() {
    val days = retainDays ?: 0
    if (days <= 0) {
      log.info("personal access token: clean-up is off (mr.pat.retain-days is {})", retainDays)
      return
    }

    val interval = TimeUnit.HOURS.toMinutes((intervalHours ?: 6).coerceAtLeast(1))
    // a few minutes after start, and not at the same moment on every MR
    val firstRun = ThreadLocalRandom.current().nextLong(2, 11)

    executor = Executors.newSingleThreadScheduledExecutor { r ->
      Thread(r, "pat-cleanup").apply { isDaemon = true }
    }.apply {
      scheduleWithFixedDelay({ cleanUp() }, firstRun, interval, TimeUnit.MINUTES)
    }
  }

  /** @return how many tokens were deleted */
  fun cleanUp(): Int {
    val days = retainDays ?: 0
    if (days <= 0) return 0

    return try {
      tokenApi.deleteEndedBefore(clock.instant().minus(Duration.ofDays(days.toLong())))
    } catch (e: Exception) {
      // a failed run is tried again at the next interval; it must not stop the schedule
      log.error("personal access token: clean-up failed", e)
      0
    }
  }

  override fun shutdown() {
    executor?.shutdownNow()
    executor = null
  }
}

/** registers the personal access token clean-up, so a server that keeps tokens can register this one feature */
class PersonalAccessTokenFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    LifecycleListeners.wrap(PersonalAccessTokenCleanup::class.java, context)
    return true
  }
}
