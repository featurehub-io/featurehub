package io.featurehub.db.services

import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbPerson
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.PersonStatus
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.SortOrder

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime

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

  def "people can be found by their status, keeping the count and the pages right"() {
    given: "someone who has registered, two who haven't (one whose link has expired), and one who was deactivated"
      def marker = ranName().toLowerCase()
      def ling = createPerson("Lingling ${marker}", "ling-${marker}@omu.example")
      def fwend = createPerson("Fwend ${marker}", "fwend-${marker}@omu.example")
      personSqlApi.create("orm-${marker}@omu.example", "Orm ${marker}", null)
      personSqlApi.create("chago-${marker}@omu.example", "Chago ${marker}", null)
      def saved = { String who -> database.find(DbPerson).where().eq("email", "${who}-${marker}@omu.example".toString()).findOne() }
      def chago = saved("chago")
      chago.tokenExpiry = LocalDateTime.now().minusDays(1)
      database.save(chago)
      personSqlApi.delete(fwend.email, true)
    and: "one who signed in with an identity provider rather than registering, and one added again after being deactivated"
      personSqlApi.create("juad-${marker}@omu.example", "Juad ${marker}", null)
      def juad = saved("juad")
      juad.whenLastAuthenticated = Instant.now()
      database.save(juad)
      def tofu = createPerson("Tofu ${marker}", "tofu-${marker}@omu.example")
      tofu.whenLastAuthenticated = Instant.now()
      database.save(tofu)
      personSqlApi.delete(tofu.email, true)
      personSqlApi.create(tofu.email, "Tofu ${marker}", null)
    and:
      def found = { PersonStatus status, Opts opts = Opts.empty(), int from = 0, int most = 20 ->
        personSqlApi.search(marker, SortOrder.ASC, from, most, Set.of(PersonType.PERSON), null, opts, [] as Set, status)
      }
      def names = { it.people*.name*.replace(" ${marker}", "") }
    expect:
      names(found(PersonStatus.ACTIVE)) == ["Juad", "Lingling"]
      names(found(PersonStatus.INVITED)) == ["Chago", "Orm", "Tofu"]
      found(PersonStatus.INVITED).personIdsWithExpiredTokens == [chago.id]
      names(found(PersonStatus.DEACTIVATED)) == ["Fwend"]
      names(found(null)) == ["Chago", "Juad", "Lingling", "Orm", "Tofu"]
    and: "a status isn't widened by asking for deactivated people too"
      names(found(PersonStatus.ACTIVE, Opts.opts(FillOpts.Archived))) == ["Juad", "Lingling"]
      names(found(null, Opts.opts(FillOpts.Archived))) == ["Chago", "Fwend", "Juad", "Lingling", "Orm", "Tofu"]
    and: "each is given the status they are found by"
      PersonStatus.values().every { status ->
        def people = found(status, Opts.opts(FillOpts.CountGroups)).searchPeople
        !people.isEmpty() && people.every { it.status == status }
      }
    and: "a page of them knows how many there are"
      names(found(PersonStatus.INVITED, Opts.empty(), 1, 1)) == ["Orm"]
      found(PersonStatus.INVITED, Opts.empty(), 1, 1).max == 3
  }

  def "someone added again after being deactivated can register with their new link"() {
    given: "someone who registered, so they have no token, and was deactivated"
      def email = "ling-${ranName()}@omu.example".toString().toLowerCase()
      createPerson("Lingling Kwong", email)
      personSqlApi.delete(email, true)
    when:
      def again = personSqlApi.create(email, "Lingling Kwong", null)
    then:
      personSqlApi.getByToken(again.token, Opts.empty()).email == email
  }

  def "a summary of a person always has a status, as clients rely on it"() {
    given:
      def ling = new Person().id(new PersonId().id(UUID.randomUUID())).name("Ling").email("ling@omu.example").version(1L)
        .personType(PersonType.PERSON).whenArchived(whenArchived)
    expect:
      PersonSqlApi.@Companion.toSearchPerson(ling, [:]).status == status
    where:
      whenArchived         | status
      null                 | PersonStatus.ACTIVE
      OffsetDateTime.now() | PersonStatus.DEACTIVATED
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
      groupSqlApi.systemAddPersonsToGroup(omuGroup.id, [ling.id], Opts.empty())
      groupSqlApi.systemAddPersonsToGroup(isaanGroup.id, [ling.id, orm.id], Opts.empty())
    expect:
      personSqlApi.groupPortfolioIds(ling.id) == [omu.id, isaan.id] as Set
      personSqlApi.groupPortfolioIds(orm.id) == [isaan.id] as Set
      personSqlApi.groupPortfolioIds(fwend.id).isEmpty()
  }
}
