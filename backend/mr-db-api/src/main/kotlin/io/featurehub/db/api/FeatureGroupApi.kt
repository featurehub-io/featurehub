package io.featurehub.db.api

import io.featurehub.mr.model.*
import java.util.*

interface FeatureGroupApi {
  class DuplicateNameException: Exception()
  class OptimisticLockingException: Exception()
  class DuplicateOrder: Exception()
  class ArchivedEnvironment: Exception()
  class ArchivedGroup: Exception()

  fun createGroup(appId: UUID, current: Person, featureGroup: FeatureGroupCreate): FeatureGroup?
  fun deleteGroup(appId: UUID, current: Person, fgId: UUID): Boolean
  fun getGroup(appId: UUID, fgId: UUID): FeatureGroup?
  fun listGroups(appId: UUID, maxPerPage: Int, filter: String?, pageNum: Int, sortOrder: SortOrder, environmentId: UUID?, appPerms: ApplicationPermissions): FeatureGroupList
  fun updateGroup(appId: UUID, current: Person, update: FeatureGroupUpdate): FeatureGroup?
  fun getFeaturesForEnvironment(appId: UUID, envId: UUID): List<FeatureGroupFeature>

  /**
   * Disables the strategies of the group with these ids, in the caller's transaction, and publishes its features again
   * so Edge stops using them: what the job that disables saved rules too slow to check does to a feature group.
   *
   * @return false if the group is archived or gone, or none of them was still enabled
   */
  fun disableStrategies(groupId: UUID, strategyIds: Set<String>, by: Person): Boolean
}
