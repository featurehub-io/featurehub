package io.featurehub.db.api

import io.featurehub.mr.model.*
import java.util.*

interface PersonApi {
  @Throws(OptimisticLockingException::class)
  fun update(id: UUID, person: Person, opts: Opts, updatedBy: UUID): Person?

  // used to determine if the database has no user, which is possible if using external auth
  /** nobody has been added yet, not counting the person FeatureHub adds for itself */
  fun noUsersExist(): Boolean
  data class PersonPagination(
    val max: Int,
    val searchPeople: List<SearchPerson>,
    val people: List<Person>,
    val personsWithOutstandingTokens: List<PersonToken>,
    val personIdsWithExpiredTokens: List<UUID>
  )

  data class PersonToken(val token: String, val id: UUID)
  class DuplicatePersonException : Exception()

  fun search(
    filter: String?, sortOrder: SortOrder?, offset: Int, max: Int,
    personTypes: Set<PersonType?>,
    sortBy: SearchPersonSortBy?,
    opts: Opts
  ): PersonPagination = search(filter, sortOrder, offset, max, personTypes, sortBy, opts, emptySet())

  /**
   * As above, leaving out the people in [excludePersonIds] (in the query, so paging and the count stay right).
   */
  fun search(
    filter: String?, sortOrder: SortOrder?, offset: Int, max: Int,
    personTypes: Set<PersonType?>,
    sortBy: SearchPersonSortBy?,
    opts: Opts,
    excludePersonIds: Set<UUID>
  ): PersonPagination = search(filter, sortOrder, offset, max, personTypes, sortBy, opts, excludePersonIds, null)

  /**
   * As above, only those with [status] when there is one, whatever [opts] says about archived people.
   */
  fun search(
    filter: String?, sortOrder: SortOrder?, offset: Int, max: Int,
    personTypes: Set<PersonType?>,
    sortBy: SearchPersonSortBy?,
    opts: Opts,
    excludePersonIds: Set<UUID>,
    status: PersonStatus?
  ): PersonPagination

  /**
   * The ids of the organisation's superusers (members of its superuser/organisation admin group).
   */
  fun superuserIds(): Set<UUID>

  /**
   * The (unarchived) portfolios this person is in a group of. The superuser group belongs to no portfolio, so it
   * isn't counted.
   */
  fun groupPortfolioIds(personId: UUID): Set<UUID>

  operator fun get(id: UUID, opts: Opts): Person?
  operator fun get(email: String, opts: Opts): Person?
  fun getByToken(token: String, opts: Opts): Person?

  @Throws(DuplicatePersonException::class)
  fun create(email: String, name: String?, createdBy: UUID?): PersonToken?
  fun createServicePerson(name: String, createdBy: UUID?): CreatedServicePerson?
  fun resetServicePersonToken(serviceAccountId: UUID): CreatedServicePerson?
  fun delete(email: String, deleteGroups: Boolean): Boolean

  fun updateV2(personId: UUID, updatePerson: UpdatePerson, updatedBy: UUID): UUID?
  fun findPeople(ids: List<UUID>, emailAddresses: List<String>): Set<UUID>
}
