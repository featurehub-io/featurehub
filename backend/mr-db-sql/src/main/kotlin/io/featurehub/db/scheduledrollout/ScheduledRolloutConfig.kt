package io.featurehub.db.scheduledrollout

import com.fasterxml.jackson.core.type.TypeReference
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.db.services.Conversions
import io.featurehub.db.services.SystemConfigChange
import io.featurehub.mr.model.UpdatedSystemConfig
import io.featurehub.systemcfg.KnownSystemConfigSource
import io.featurehub.systemcfg.ReadOnlySystemConfig
import io.featurehub.systemcfg.ValidSystemConfig
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * How often each server looks for scheduled rollouts with something to do. Whoever runs the servers can set the shortest
 * there may be, which wins over a setting that was saved before it.
 */
class ScheduledRolloutConfig @Inject constructor(
  private val conversions: Conversions,
  private val organisations: ScheduledRolloutOrganisations
) : KnownSystemConfigSource {
  private data class Read(val seconds: Int, val at: Instant)

  @Volatile
  private var read: Read? = null

  val floor: Int = floor(FallbackPropertyConfig.getConfig(FLOOR_PROPERTY))

  /** the setting, or the shortest there may be if that is longer. Another server's change is seen within a minute. */
  fun pollSeconds(): Int {
    if (!organisations.organisationSetsPollInterval) return floor
    val now = Instant.now()
    read?.let { if (it.at.isAfter(now.minus(REMEMBERED_FOR))) return it.seconds.coerceAtLeast(floor) }

    val stored = if (!conversions.hasOrganisation()) null else
      QDbSystemConfig().id.key.eq(cfg_poll_seconds).id.orgId.eq(conversions.organizationId()).findOne()?.value
    val seconds = stored?.trim()?.removeSurrounding("\"")?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_SECONDS
    read = Read(seconds, now)
    return seconds.coerceAtLeast(floor)
  }

  override fun presaveUpdateCheck(changes: List<UpdatedSystemConfig>, orgId: UUID): String? {
    val change = changes.find { it.key == cfg_poll_seconds } ?: return null
    val value = change.value ?: return null // cleared: back to the default
    val seconds = wholeNumber(value)
    return if (seconds == null || seconds < floor) {
      "$cfg_poll_seconds must be a whole number of seconds, and at least $floor"
    } else null
  }

  private fun wholeNumber(value: Any): Int? = try {
    if (value is Number) BigDecimal(value.toString()).intValueExact() else null
  } catch (e: ArithmeticException) {
    null
  } catch (e: NumberFormatException) {
    null
  }

  override fun configUpdateCheck(changes: Map<String, SystemConfigChange>, orgId: UUID) {
    if (changes.containsKey(cfg_poll_seconds)) read = null
  }

  override val name: String = "scheduled-rollout"
  override val knownConfig: List<ValidSystemConfig> = listOf(
    ValidSystemConfig(
      cfg_poll_seconds,
      "How often, in seconds, to look for scheduled rollouts with a change to make. A change is made up to this long " +
        "after its time.",
      false, intRef, true, DEFAULT_SECONDS,
      // nobody can change it where it isn't used
      internalOnly = !organisations.organisationSetsPollInterval
    )
  )
  override val readOnlyConfg: List<ReadOnlySystemConfig> = listOf()

  companion object {
    private val log: Logger = LoggerFactory.getLogger(ScheduledRolloutConfig::class.java)
    private val intRef = object : TypeReference<Int>() {}
    private val REMEMBERED_FOR = Duration.ofMinutes(1)

    const val cfg_poll_seconds = "scheduled-rollout.poll-seconds"
    const val FLOOR_PROPERTY = "mr.scheduled-rollout.min-poll-seconds"
    const val DEFAULT_SECONDS = 15

    /** a floor that isn't a positive whole number would leave nothing to keep the setting sensible */
    fun floor(property: String?): Int {
      if (property == null) return DEFAULT_SECONDS
      val seconds = property.trim().toIntOrNull()
      if (seconds != null && seconds > 0) return seconds
      log.error("{} is {}, which isn't a positive whole number, so {} is used", FLOOR_PROPERTY, property, DEFAULT_SECONDS)
      return DEFAULT_SECONDS
    }
  }
}
