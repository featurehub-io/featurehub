package io.featurehub.db.api

import io.featurehub.mr.model.SearchApplication
import io.featurehub.mr.model.SearchFeature
import io.featurehub.mr.model.SearchResultItem
import java.util.*

/**
 * Finds features and applications by text for the Admin UI's search box. Each method returns only what the person
 * could already open through the other APIs, so a search never shows more than browsing would.
 */
interface SearchApi {
  /** at most [max] items, and whether there were more */
  data class Found<T>(val items: List<T>, val more: Boolean)

  /** what [findAll] found of each kind */
  data class All(
    val features: Found<SearchFeature>,
    val applications: Found<SearchApplication>,
    val serviceAccounts: Found<SearchResultItem>,
    val applicationStrategies: Found<SearchResultItem>,
    val portfolioStrategies: Found<SearchResultItem>,
    val featureGroups: Found<SearchResultItem>,
    val scheduledRollouts: Found<SearchResultItem>,
  )

  /**
   * Every kind below at once, each by its own rule, working out only once what the person may see (rather than once
   * for each kind, as calling them one by one does).
   */
  fun findAll(personId: UUID, text: String, portfolioId: UUID?, max: Int): All

  /**
   * Features whose key or name contains [text] (ignoring case), in applications whose features the person may read:
   * every application for a superuser, otherwise those where a group they are in has an application role, or an
   * environment role that is not empty. This is the rule `ApplicationApi.personIsFeatureReader` applies.
   */
  fun findFeatures(personId: UUID, text: String, portfolioId: UUID?, max: Int): Found<SearchFeature>

  /**
   * Applications whose name contains [text] (ignoring case) that the person could list or open: every application for
   * a superuser, every application in a portfolio they administer, otherwise those where a group they are in has a
   * role in the application, or a permission in one of its environments.
   */
  fun findApplications(personId: UUID, text: String, portfolioId: UUID?, max: Int): Found<SearchApplication>

  /**
   * Service accounts whose name contains [text], in portfolios the person is in any group of (every portfolio for a
   * superuser): the rule of the portfolio's own service account list.
   */
  fun findServiceAccounts(personId: UUID, text: String, portfolioId: UUID?, max: Int): Found<SearchResultItem>

  /**
   * Portfolio strategies whose name contains [text], in portfolios the person is in any group of (every portfolio for
   * a superuser): the rule of the portfolio's own strategy list.
   */
  fun findPortfolioStrategies(personId: UUID, text: String, portfolioId: UUID?, max: Int): Found<SearchResultItem>

  /**
   * Application strategies whose name contains [text], in applications whose features the person may read, or in a
   * portfolio they administer (every application for a superuser): the rule of the application's own strategy list.
   */
  fun findApplicationStrategies(personId: UUID, text: String, portfolioId: UUID?, max: Int): Found<SearchResultItem>

  /**
   * Feature groups whose name contains [text], in environments where a group the person is in holds a role that is not
   * empty, or in a portfolio they administer (every environment for a superuser): the rule of the feature group list.
   */
  fun findFeatureGroups(personId: UUID, text: String, portfolioId: UUID?, max: Int): Found<SearchResultItem>

  /**
   * Scheduled rollouts whose name contains [text], in the same environments as [findFeatureGroups]: the rule of the
   * environment's own rollout list.
   */
  fun findScheduledRollouts(personId: UUID, text: String, portfolioId: UUID?, max: Int): Found<SearchResultItem>
}
