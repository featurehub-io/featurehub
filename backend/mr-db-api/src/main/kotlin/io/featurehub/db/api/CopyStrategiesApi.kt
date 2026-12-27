package io.featurehub.db.api

import io.featurehub.mr.model.CopiedStrategies
import io.featurehub.mr.model.CopyStrategies
import io.featurehub.mr.model.CopyStrategiesRefusalCode
import io.featurehub.mr.model.CopyStrategiesRefusalReason
import java.util.UUID

/** Copies strategies and feature groups from one environment of an application to another */
interface CopyStrategiesApi {
  /** they can see both environments, but can't change what this changes */
  class NotAllowed(message: String) : RuntimeException(message)

  /** nothing was copied */
  class Refused(val reasons: List<CopyStrategiesRefusalReason>) : RuntimeException(reasons.joinToString("; ") { it.message }) {
    /** whether what was sent isn't right, rather than not being possible now */
    val invalid: Boolean get() = reasons.any { it.code in notRight }

    companion object {
      private val notRight = setOf(
        CopyStrategiesRefusalCode.INVALID, CopyStrategiesRefusalCode.PERCENTAGE_OVER_100,
        CopyStrategiesRefusalCode.UNSAFE_REGEX, CopyStrategiesRefusalCode.GROUP_INCOMPLETE
      )
    }
  }

  /**
   * Copies everything in [copy] to the environment, or nothing. Each feature that changes gets one new version, and sends
   * one webhook, however much was copied to it.
   *
   * @return what changed, or null if there is no such environment or [personId] can't see it
   */
  @Throws(NotAllowed::class, Refused::class)
  fun copy(toEnvironmentId: UUID, copy: CopyStrategies, personId: UUID): CopiedStrategies?
}
