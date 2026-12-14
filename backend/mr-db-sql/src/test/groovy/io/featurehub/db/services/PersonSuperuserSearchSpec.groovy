package io.featurehub.db.services

import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbPerson
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.PersonType

class PersonSuperuserSearchSpec extends BaseSpec {
  PersonSqlApi personSqlApi

  def setupSpec() {
    baseSetupSpec()
  }

  // 1.10.x: BaseSpec has neither of these helpers, which main's has
  String ranName() {
    return UUID.randomUUID().toString().replace('-', '').substring(0, 10)
  }

  DbPerson createPerson(String name, String email) {
    DbPerson person = new DbPerson.Builder().name(name).email(email).build()
    database.save(person)
    return person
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

  def "a person's group portfolios are the portfolios of the groups they are in"() {
    given: "two portfolios, each with a group"
      def portfolioApi = new PortfolioSqlApi(database, convertUtils, archiveStrategy)
      def omu = portfolioApi.createPortfolio(new CreatePortfolio().name("omu ${ranName()}").description("omu"), Opts.empty(), superuser)
      def isaan = portfolioApi.createPortfolio(new CreatePortfolio().name("isaan ${ranName()}").description("isaan"), Opts.empty(), superuser)
      def omuGroup = groupSqlApi.createGroup(omu.id, new CreateGroup().name("omu admins").admin(true), superPerson)
      def isaanGroup = groupSqlApi.createGroup(isaan.id, new CreateGroup().name("isaan team"), superPerson)
    and: "one person in both groups, one in just one, one in none"
      def ling = createPerson("Lingling Kwong", "ling-${ranName()}@omu.example".toLowerCase())
      def orm = createPerson("Orm Kornaphat", "orm-${ranName()}@omu.example".toLowerCase())
      def fwend = createPerson("Fwend", "fwend-${ranName()}@isaan.example".toLowerCase())
      groupSqlApi.addPersonsToGroup(omuGroup.id, [ling.id], Opts.empty())
      groupSqlApi.addPersonsToGroup(isaanGroup.id, [ling.id, orm.id], Opts.empty())
    expect:
      personSqlApi.groupPortfolioIds(ling.id) == [omu.id, isaan.id] as Set
      personSqlApi.groupPortfolioIds(orm.id) == [isaan.id] as Set
      personSqlApi.groupPortfolioIds(fwend.id).isEmpty()
  }
}
