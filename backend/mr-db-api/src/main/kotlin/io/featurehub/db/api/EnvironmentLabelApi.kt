package io.featurehub.db.api

import io.featurehub.mr.model.CreateEnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabelHistoryResult
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.UpdateEnvironmentLabel
import java.util.UUID

/**
 * A portfolio's environment labels. Changing a label never changes a feature value that exists: a label's defaults
 * apply only to values made after it is set (see FeatureValueDefaults). Every change is recorded in the label's
 * history.
 */
interface EnvironmentLabelApi {
  class DuplicateLabelNameException : RuntimeException()
  class LabelNotFoundException : RuntimeException()
  /** an environment was given a label that isn't one of its portfolio's */
  class LabelNotInPortfolioException : RuntimeException()
  /**
   * the portfolio's production label, which an environment created or set as a production one gets, was to stop
   * being shown as production: an environment set as a production one would then silently not be one
   */
  class ProductionLabelMustBeShownAsProductionException : RuntimeException()
  /**
   * the portfolio's production label was to be removed: it is kept for compatibility, as the label an environment
   * created or set as a production one gets, so it stays. A portfolio that doesn't want it simply doesn't use it.
   */
  class ProductionLabelCantBeRemovedException : RuntimeException()

  fun list(portfolioId: UUID, includeEnvironments: Boolean): List<EnvironmentLabel>?

  fun get(portfolioId: UUID, labelId: UUID, includeEnvironments: Boolean): EnvironmentLabel?

  @Throws(DuplicateLabelNameException::class)
  fun create(portfolioId: UUID, label: CreateEnvironmentLabel, createdBy: Person): EnvironmentLabel?

  @Throws(DuplicateLabelNameException::class, LabelNotFoundException::class, OptimisticLockingException::class,
    ProductionLabelMustBeShownAsProductionException::class)
  fun update(portfolioId: UUID, labelId: UUID, label: UpdateEnvironmentLabel, updatedBy: Person): EnvironmentLabel

  @Throws(LabelNotFoundException::class, OptimisticLockingException::class, ProductionLabelCantBeRemovedException::class)
  fun delete(portfolioId: UUID, labelId: UUID, version: Long, deletedBy: Person)

  /**
   * @return the label's changes, newest first (none for a label the portfolio never had), or null if there is no such
   * portfolio
   */
  fun history(portfolioId: UUID, labelId: UUID, max: Int?, page: Int?): EnvironmentLabelHistoryResult?
}
