package io.featurehub.db.services

import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.mr.model.PersonStatus
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.SearchPersonSortBy
import io.featurehub.mr.model.SortOrder
import spock.lang.Shared

/** Everyone who hasn't registered has the same name, none, so the name alone doesn't say which page someone is on. */
class PersonSearchPagesSpec extends BaseSpec {
  @Shared PersonSqlApi personSqlApi
  @Shared Set<String> invited

  def setupSpec() {
    baseSetupSpec()
    personSqlApi = new PersonSqlApi(database, convertUtils, archiveStrategy, groupSqlApi)
    invited = (1..250).collect { "ling${it}@no-names.search-pages.example".toString() } as Set
    invited.each { personSqlApi.create(it, null, superPerson.id.id) }
    ['orm', 'Fwend', 'Kornaphat', 'chago'].each {
      personSqlApi.create("${it}@names.search-pages.example".toString().toLowerCase(), it, superPerson.id.id)
    }
  }

  def "each person is on one page only when sorted by #sortBy #order"() {
    when:
      def pages = [0, 100, 200].collect { start ->
        personSqlApi.search('@no-names.search-pages.example', order, start, 100, Set.of(PersonType.PERSON), sortBy,
          Opts.opts(FillOpts.CountGroups), Set.of(), status).searchPeople*.email
      }
    then:
      pages*.size() == [100, 100, 50]
      pages.flatten().toSet() == invited
    where:
      order          | sortBy                              | status
      null           | null                                | null
      SortOrder.ASC  | null                                | null
      SortOrder.DESC | SearchPersonSortBy.NAME             | null
      SortOrder.ASC  | SearchPersonSortBy.ACTIVATIONSTATUS | null
      SortOrder.DESC | SearchPersonSortBy.ACTIVATIONSTATUS | null
      SortOrder.ASC  | null                                | PersonStatus.INVITED
  }

  def "people who have names are still in the order of them, whatever the case"() {
    when:
      def found = personSqlApi.search('@names.search-pages.example', order, 0, 100, Set.of(PersonType.PERSON), null, Opts.empty(), Set.of(), null).people*.name
    then:
      found == names
    where:
      order          | names
      SortOrder.ASC  | ['chago', 'Fwend', 'Kornaphat', 'orm']
      SortOrder.DESC | ['orm', 'Kornaphat', 'Fwend', 'chago']
  }
}
