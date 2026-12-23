package io.featurehub.db.messaging

import io.cloudevents.CloudEvent
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.MultiFeatureValueUpdate
import io.featurehub.db.api.RolloutStrategyUpdate
import io.featurehub.db.api.SingleFeatureValueUpdate
import io.featurehub.db.api.SingleNullableFeatureValueUpdate
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RolloutStrategy
import java.util.UUID

data class FeatureMessagingParameter @JvmOverloads constructor(
  val featureValue: DbFeatureValue,
  val lockUpdate: SingleFeatureValueUpdate<Boolean>,
  val defaultValueUpdate: SingleNullableFeatureValueUpdate<String?>,
  val retiredUpdate: SingleFeatureValueUpdate<Boolean>,
  val strategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
  val applicationStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
  val portfolioStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
  val versionUpdate: SingleNullableFeatureValueUpdate<Long>,
  val featureGroupStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy> = MultiFeatureValueUpdate(),
  val operation: FeatureMessagingOperation,
  // the feature's own key and type, which change for every value of the feature at once
  val keyUpdate: SingleNullableFeatureValueUpdate<String> = SingleNullableFeatureValueUpdate(),
  val valueTypeUpdate: SingleNullableFeatureValueUpdate<FeatureValueType> = SingleNullableFeatureValueUpdate(),
)

interface FeatureMessagingPublisher {
  /**
   * Sets off the chain in motion of publishing a cloud event. This sets it all up, creates all the
   * data and forms a cloud event that it subsequently sends back to the caller, before proceeding to
   * send it to downstream systems.
   */
  fun publish(featureMessagingParameter: FeatureMessagingParameter, orgId: UUID)
}
