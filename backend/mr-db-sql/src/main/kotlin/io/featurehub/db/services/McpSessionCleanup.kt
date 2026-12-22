package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.db.api.McpSessionApi
import io.featurehub.lifecycle.LifecycleShutdown
import io.featurehub.lifecycle.LifecycleStarted
import io.featurehub.metrics.MetricsCollector
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit

/**
 * Deletes AI assistant connections that ended more than `mcp.retain-days` ago, with expired authorization codes and
 * pending authorization requests. Until then ended connections stay in people's lists. Every MR runs it; the delete is
 * the same whichever runs first.
 */
class McpSessionCleanup @Inject constructor(
  private val sessionApi: McpSessionApi
) : LifecycleStarted, LifecycleShutdown {
  /** how long an ended connection is kept. 0 or less turns the clean-up off. */
  @ConfigKey("mcp.retain-days")
  var retainDays: Int? = 30

  @ConfigKey("mcp.cleanup-interval-hours")
  var intervalHours: Long? = 6

  var clock: Clock = Clock.systemUTC()

  private var executor: ScheduledExecutorService? = null

  init {
    DeclaredConfigResolver.resolve(this)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(McpSessionCleanup::class.java)
    private val failures = MetricsCollector.counter("mr_mcp_cleanup_failures", "MCP connection clean-up runs that failed")
  }

  override fun started() {
    if ((retainDays ?: 0) <= 0) {
      log.info("mcp: clean-up is off (mcp.retain-days is {})", retainDays)
      return
    }

    val interval = TimeUnit.HOURS.toMinutes((intervalHours ?: 6).coerceAtLeast(1))
    val firstRun = ThreadLocalRandom.current().nextLong(2, 11)

    executor = Executors.newSingleThreadScheduledExecutor { r ->
      Thread(r, "mcp-cleanup").apply { isDaemon = true }
    }.apply {
      scheduleWithFixedDelay({ cleanUp() }, firstRun, interval, TimeUnit.MINUTES)
    }
  }

  /** @return how many connections were deleted */
  fun cleanUp(): Int {
    val days = retainDays ?: 0
    if (days <= 0) return 0

    val before = clock.instant().minus(Duration.ofDays(days.toLong()))
    val limit = McpSessionSqlApi.MAX_DELETE_BATCH
    var deleted = 0

    return try {
      do {
        val batch = sessionApi.deleteEndedBefore(before, limit)
        deleted += batch
      } while (batch >= limit)
      deleted
    } catch (e: Throwable) {
      // tried again at the next interval: anything escaping a scheduled task cancels every later run
      failures.inc()
      log.error("mcp: clean-up failed after deleting {}", deleted, e)
      deleted
    }
  }

  override fun shutdown() {
    executor?.shutdownNow()
    executor = null
  }
}
