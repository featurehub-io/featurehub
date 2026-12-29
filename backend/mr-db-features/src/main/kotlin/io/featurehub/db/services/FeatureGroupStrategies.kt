package io.featurehub.db.services

import io.featurehub.db.api.MultiFeatureValueUpdate
import io.featurehub.db.api.RolloutStrategyUpdate
import io.featurehub.mr.model.RolloutStrategy
import java.util.Objects

object FeatureGroupStrategies {
  /**
   * What changed in the feature group strategies that apply to one feature in an environment, for the message about it.
   */
  fun diff(
    before: List<RolloutStrategy>,
    after: List<RolloutStrategy>
  ): MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy> {
    val updates = mutableListOf<RolloutStrategyUpdate>()
    val beforeById = before.associateBy { it.id }
    val afterById = after.associateBy { it.id }

    afterById.forEach { (id, newStrategy) ->
      val oldStrategy = beforeById[id]
      if (oldStrategy == null) {
        updates.add(RolloutStrategyUpdate(type = "added", new = newStrategy))
      } else if (!Objects.deepEquals(oldStrategy, newStrategy)) {
        updates.add(RolloutStrategyUpdate(type = "changed", old = oldStrategy, new = newStrategy))
      }
    }

    beforeById.forEach { (id, oldStrategy) ->
      if (!afterById.containsKey(id)) {
        updates.add(RolloutStrategyUpdate(type = "deleted", old = oldStrategy))
      }
    }

    return MultiFeatureValueUpdate(updates.isNotEmpty(), updates, mutableListOf(), listOf())
  }
}
