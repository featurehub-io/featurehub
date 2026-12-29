package io.featurehub.db.services

import io.featurehub.db.api.EnvironmentPermissions
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.listener.FeatureUpdateBySDKApi
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.query.QDbServiceAccount
import io.featurehub.db.model.query.QDbServiceAccountEnvironment
import io.ebean.DuplicateKeyException
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.RoleType
import jakarta.inject.Inject
import jakarta.persistence.OptimisticLockException
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.*
import java.util.function.Function

class TestSDKFeatureUpdateServiceImpl @Inject constructor(private val updateFeatureApi: UpdateFeatureApi) :
  FeatureUpdateBySDKApi {
  private val log: Logger = LoggerFactory.getLogger(TestSDKFeatureUpdateServiceImpl::class.java)

  @Throws(RolloutStrategyValidator.InvalidStrategyCombination::class)
  override fun updateFeatureFromTestSdk(
    sdkUrl: String, envId: UUID, featureKey: String, updatingValue: Boolean,
    updatingLock: Boolean,
    buildFeatureValue: Function<FeatureValueType, FeatureValue>
  ) {
    val account = QDbServiceAccount()
      .select(QDbServiceAccount.Alias.id, QDbServiceAccount.Alias.sdkPerson.id)
      .whenArchived.isNull
      .or().apiKeyClientEval.eq(sdkUrl).apiKeyServerEval.eq(sdkUrl).endOr()
      .findOne() ?: return

    // Edge checks the key's permissions before it sends the update, but the update is only as good as whoever sent
    // it: so the service account must have access to this environment, and only its own roles in it are used
    val roles = QDbServiceAccountEnvironment()
      .select(QDbServiceAccountEnvironment.Alias.permissions)
      .serviceAccount.id.eq(account.id)
      .environment.id.eq(envId)
      .environment.whenArchived.isNull
      .findOne()?.let { roles(it.permissions) }

    if (roles.isNullOrEmpty()) {
      log.warn("test-sdk: service account {} has no access to environment {}, ignoring update to {}",
        account.id, envId, featureKey)
      return
    }

    val feature = QDbApplicationFeature()
      .select(QDbApplicationFeature.Alias.id, QDbApplicationFeature.Alias.valueType)
      .parentApplication.environments.id.eq(envId).key.eq(featureKey)
      .findOne()
      ?: return

    // we need to know the current version if it exists at all

    val newValue = buildFeatureValue.apply(feature.valueType)
    val unlocking = updatingLock && newValue.locked == false

    // Edge should have refused these already. Without this, an update the roles don't allow would still save (and
    // publish) a value with no history, or fail with an error
    val missingRole = when {
      updatingValue && !EnvironmentPermissions.canSetValue(roles) -> RoleType.SET_VALUE
      updatingLock && newValue.locked == true && !roles.contains(RoleType.LOCK) -> RoleType.LOCK
      unlocking && !roles.contains(RoleType.UNLOCK) -> RoleType.UNLOCK
      else -> null
    }
    if (missingRole != null) {
      log.warn("test-sdk: service account {} lacks {} in environment {}, ignoring update to {}",
        account.id, missingRole, envId, featureKey)
      return
    }

    var fv = QDbFeatureValue().environment.id.eq(envId).feature.eq(feature).findOne()
    fv?.let { matchExisting(newValue, it) }

    val perms = PersonFeaturePermission(Person().id(PersonId().id(account.sdkPerson.id)), roles.toSet())

    var count = 0
    var saved = false
    while (count++ < 10 && !saved) {
      // a locked value can't have its value changed unless this update unlocks it. Checked each time round, as the
      // value may have been locked since: the update would fail, and that failure looks like a concurrent change
      if (updatingValue && fv?.isLocked == true && !unlocking) {
        log.warn("test-sdk: feature {} is locked in environment {}, ignoring value change", featureKey, envId)
        return
      }

      try {
        if (fv == null) {
          // in data from before every feature had a value in every environment: made as it would have been, then updated
          log.trace("test-sdk: no value yet, making it")
          try {
            // the test SDK doesn't send retired, so it stays as the value is made (as matchExisting does for one there)
            updateFeatureApi.updateMissingFeatureValueForEnvironment(envId, featureKey, newValue, perms, updatingValue,
              updatingLock, keepRetired = true)
          } catch (e: FeatureApi.LockedException) {
            // as for a value that was there: where it starts locked, its value can't change unless this unlocks it
            log.warn("test-sdk: feature {} is locked in environment {}, ignoring value change", featureKey, envId)
            return
          }
        } else {
          updateFeatureApi.onlyUpdateFeatureValueForEnvironment(newValue, perms, fv, updatingValue, updatingLock)
        }
        saved = true
      } catch (e: Exception) {
        // someone else changed (or created) the value at the same time: try again against what is there now
        if (e !is OptimisticLockingException && e !is OptimisticLockException && e !is DuplicateKeyException) {
          throw e
        }

        log.trace("test-sdk: missed update due to a concurrent change {}", count)
        if (fv == null) {
          fv = QDbFeatureValue().environment.id.eq(envId).feature.eq(feature).findOne()
        } else {
          fv.refresh()
        }

        fv?.let { matchExisting(newValue, it) }
      }
    }
    if (!saved) {
      log.error("Unable to save feature update from TestSDK due to continual optimistic lock issues")
    }
  }

  // the update is against the value as it is now; the test SDK doesn't send retired, so it stays as it is
  private fun matchExisting(newValue: FeatureValue, existing: DbFeatureValue) {
    newValue.version(existing.version)
    newValue.id(existing.id)
    newValue.retired(existing.retired)
  }

  private fun roles(permissions: String?): List<RoleType> =
    permissions?.split(",")?.mapNotNull { name ->
      try {
        RoleType.valueOf(name.trim())
      } catch (e: IllegalArgumentException) {
        null
      }
    }?.distinct() ?: listOf()
}
