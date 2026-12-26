package io.featurehub.mr.resources

import io.featurehub.db.api.SearchApi
import io.featurehub.mr.api.PersonServiceDelegate
import io.featurehub.mr.api.SearchServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.SearchResultPerson
import io.featurehub.mr.model.SearchResults
import jakarta.inject.Inject
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.core.SecurityContext

/**
 * The Admin UI's search box: features, applications and people in one call. It finds nothing the caller couldn't
 * already open: features and applications follow the rules in [SearchApi], and people come from the person search
 * itself ([PersonServiceDelegate.findPeople]), so whoever may not search for people gets none, and whoever may gets
 * exactly what that search would give them, with only names and email addresses passed on.
 */
class SearchResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val searchApi: SearchApi,
  private val personSearch: PersonServiceDelegate,
) : SearchServiceDelegate {
  override fun search(
    q: String,
    holder: SearchServiceDelegate.SearchHolder,
    securityContext: SecurityContext
  ): SearchResults {
    val text = q.trim()
    if (text.length < MIN_QUERY || text.length > MAX_QUERY) {
      throw BadRequestException("The search must be $MIN_QUERY to $MAX_QUERY characters")
    }
    val max = holder.max ?: DEFAULT_MAX
    if (max < 1 || max > MAX_PER_KIND) throw BadRequestException("max must be 1 to $MAX_PER_KIND")

    val personId = authManager.who(securityContext)

    val features = searchApi.findFeatures(personId, text, holder.portfolioId, max)
    val applications = searchApi.findApplications(personId, text, holder.portfolioId, max)
    val pid = holder.portfolioId
    val serviceAccounts = searchApi.findServiceAccounts(personId, text, pid, max)
    val applicationStrategies = searchApi.findApplicationStrategies(personId, text, pid, max)
    val portfolioStrategies = searchApi.findPortfolioStrategies(personId, text, pid, max)
    val featureGroups = searchApi.findFeatureGroups(personId, text, pid, max)
    val scheduledRollouts = searchApi.findScheduledRollouts(personId, text, pid, max)

    val results = SearchResults()
      .features(features.items)
      .moreFeatures(features.more)
      .applications(applications.items)
      .moreApplications(applications.more)
      .people(listOf())
      .morePeople(false)
      .peopleSearched(false)
      .serviceAccounts(serviceAccounts.items)
      .moreServiceAccounts(serviceAccounts.more)
      .applicationStrategies(applicationStrategies.items)
      .moreApplicationStrategies(applicationStrategies.more)
      .portfolioStrategies(portfolioStrategies.items)
      .morePortfolioStrategies(portfolioStrategies.more)
      .featureGroups(featureGroups.items)
      .moreFeatureGroups(featureGroups.more)
      .scheduledRollouts(scheduledRollouts.items)
      .moreScheduledRollouts(scheduledRollouts.more)

    // people belong to the organisation, not a portfolio, so they are looked for whatever the portfolio
    try {
      val found = personSearch.findPeople(PersonServiceDelegate.FindPeopleHolder().apply {
        filter = text
        startAt = 0
        pageSize = max + 1
        personTypes = listOf(PersonType.PERSON)
        includeGroups = false
        countGroups = false
        includeDeactivated = false
        includeLastLoggedIn = false
      }, securityContext)

      val people = (found.people ?: listOf())
        .filter { it.whenArchived == null && it.personType != PersonType.SERVICEACCOUNT && it.id != null }

      results
        .people(people.take(max).map { p ->
          SearchResultPerson().id(p.id!!.id).name(p.name ?: "").email(p.email ?: "")
        })
        .morePeople(people.size > max)
        .peopleSearched(true)
    } catch (e: ForbiddenException) {
      // they may not search for people: that isn't an error for the search box
    }

    return results
  }

  companion object {
    const val MIN_QUERY = 2
    const val MAX_QUERY = 100
    const val DEFAULT_MAX = 5
    const val MAX_PER_KIND = 20
  }
}
