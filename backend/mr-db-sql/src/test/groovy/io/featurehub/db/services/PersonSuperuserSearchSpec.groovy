package io.featurehub.db.services

import io.featurehub.db.api.Opts
import io.featurehub.mr.model.PersonType

class PersonSuperuserSearchSpec extends BaseSpec {
  PersonSqlApi personSqlApi

  def setupSpec() {
    baseSetupSpec()
  }

  def setup() {
    personSqlApi = new PersonSqlApi(database, convertUtils, archiveStrategy, groupSqlApi)
  }

  def "the superuser ids are the members of the organisation admin group"() {
    given: "a person who isn't a superuser"
      def kwong = createPerson("Lingling Kwong", "lingling-${ranName()}@kwong-pastry.example".toLowerCase())
    when:
      def ids = personSqlApi.superuserIds()
    then:
      ids.contains(superuser)
      !ids.contains(kwong.id)
  }

  def "a search can leave the superusers out, keeping the count right"() {
    given: "a person who isn't a superuser, findable by a shared filter"
      def marker = ranName().toLowerCase()
      def orm = createPerson("Orm Kornaphat ${marker}", "orm-${marker}@omu.example")
    and: "the superuser is findable by the same filter"
      dbSuperPerson.name = "Irina ${marker}"
      database.save(dbSuperPerson)
    when: "i search without excluding anyone"
      def all = personSqlApi.search(marker, null, 0, 20, Set.of(PersonType.PERSON), null, Opts.empty())
    and: "i search leaving the superusers out"
      def scoped = personSqlApi.search(marker, null, 0, 20, Set.of(PersonType.PERSON), null, Opts.empty(),
        personSqlApi.superuserIds())
    then:
      all.people*.id*.id.toSet() == [superuser, orm.id].toSet()
      all.max == 2
      scoped.people*.id*.id == [orm.id]
      scoped.max == 1
    cleanup:
      dbSuperPerson.name = "Irina"
      database.save(dbSuperPerson)
  }
}
