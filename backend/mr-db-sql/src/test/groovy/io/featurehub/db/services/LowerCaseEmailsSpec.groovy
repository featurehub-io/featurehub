package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonApi
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.utils.LowerCaseEmails
import io.featurehub.mr.model.SetupSiteAdmin
import io.featurehub.mr.model.UpdatePerson

/**
 * Emails are always stored in lower case, whoever saves them, and the after-migration job lower-cases the addresses
 * stored before that, leaving alone two people whose addresses differ only in their capitals.
 */
class LowerCaseEmailsSpec extends Base2Spec {
  PersonSqlApi personSqlApi

  def setup() {
    personSqlApi = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi)
  }

  String uniq() {
    return ranName().toLowerCase()
  }

  def "an admin who changes someone's email in capitals stores it in lower case"() {
    given: "people are created in transactions of their own, which have to see the superuser who creates them"
      db.currentTransaction().commit()
      def u = uniq()
      def ling = personSqlApi.createPerson("ling-${u}@kwongpastry.example", "Ling", "password123", superuser, Opts.empty())
    when: "an admin types her new address in capitals"
      personSqlApi.updateV2(ling.id.id,
        new UpdatePerson().version(ling.version).email(" Lingling.Kwong-${u}@KwongPastry.Example ".toString()), superuser)
    then:
      storedEmail(ling.id.id) == "lingling.kwong-${u}@kwongpastry.example"
  }

  def "the first superuser's email is stored in lower case at setup"() {
    given: "a site with no organisation yet"
      def u = uniq()
      def notSetUp = Stub(Conversions) { hasOrganisation() >> false }
    when: "Orm sets it up, typing their address in capitals"
      new SetupSqlApi(notSetUp).setup(new SetupSiteAdmin().emailAddress("Orm-${u}@OmuAndCo.Example".toString())
        .name('Orm').password('keep-silent'))
    then:
      emailStored("orm-${u}@omuandco.example".toString())
  }

  def "stored addresses in capitals are lower-cased, leaving alone two that differ only in their capitals"() {
    given: "Orm's address was stored in capitals"
      def u = uniq()
      def orm = person("orm-${u}@omuandco.example")
      storeEmail(orm, "ORM-${u}@OmuAndCo.Example")
      def ormVersion = version(orm)
    and: "Ling has her address in lower case, and Fwend has it too, in capitals"
      def ling = person("ling-${u}@kwongpastry.example")
      def fwend = person("fwend-${u}@kwongpastry.example")
      storeEmail(fwend, "LING-${u}@KwongPastry.Example")
    when:
      new LowerCaseEmails(db).lowerCase()
    then: "Orm's address is in lower case, and that isn't an edit of Orm"
      storedEmail(orm) == "orm-${u}@omuandco.example"
      version(orm) == ormVersion
    and: "Ling and Fwend keep the addresses they had, and are reported as a clash"
      storedEmail(ling) == "ling-${u}@kwongpastry.example"
      storedEmail(fwend) == "LING-${u}@KwongPastry.Example"
      new LowerCaseEmails(db).clashes().find { group -> group*.id.contains(ling) }*.id as Set == [ling, fwend] as Set
  }

  def "someone whose address clashes, left in capitals, can still be edited when their address comes back as it is"() {
    given: "Ling has her address in lower case, and Fwend has it too, in capitals"
      def u = uniq()
      def ling = person("ling-${u}@kwongpastry.example")
      def fwend = person("fwend-${u}@kwongpastry.example")
      storeEmail(fwend, "LING-${u}@KwongPastry.Example")
      db.currentTransaction().commitAndContinue()
    when: "an admin renames Fwend, and the admin app sends their address back as it is"
      def saved = personSqlApi.updateV2(fwend, new UpdatePerson().version(version(fwend)).name('Fwend')
        .email("LING-${u}@KwongPastry.Example".toString()), superuser)
    then: "the name is saved, and the address left as it was"
      saved == fwend
      storedName(fwend) == 'Fwend'
      storedEmail(fwend) == "LING-${u}@KwongPastry.Example"
      storedEmail(ling) == "ling-${u}@kwongpastry.example"
  }

  def "a new person with spaces around the address of someone who exists is that person, not a second one"() {
    given:
      db.currentTransaction().commit()
      def u = uniq()
      def ling = personSqlApi.createPerson("ling-${u}@kwongpastry.example", "Ling", "password123", superuser, Opts.empty())
    when: "the address is sent again with spaces around it"
      personSqlApi.create(" ling-${u}@kwongpastry.example ".toString(), "Ling", superuser)
    then: "they already exist (a 409), rather than the database refusing a second one (a 500)"
      thrown(PersonApi.DuplicatePersonException)
      emailCount("ling-${u}@kwongpastry.example".toString()) == 1
  }

  UUID person(String email) {
    def person = new DbPerson.Builder().email(email).name(email).build()
    db.save(person)
    return person.id
  }

  @CompileStatic
  static boolean emailStored(String email) {
    return new QDbPerson().email.eq(email).exists()
  }

  @CompileStatic
  static String storedName(UUID personId) {
    return new QDbPerson().select(QDbPerson.Alias.name).id.eq(personId).findOne().name
  }

  @CompileStatic
  static int emailCount(String email) {
    return new QDbPerson().email.eq(email).findCount()
  }

  @CompileStatic
  static long version(UUID personId) {
    return new QDbPerson().id.eq(personId).findOne().version
  }

  @CompileStatic
  static String storedEmail(UUID personId) {
    return new QDbPerson().select(QDbPerson.Alias.email).id.eq(personId).findOne().email
  }

  /** as it was stored before addresses were lower-cased: straight to the column, past [DbPerson.setEmail] */
  @CompileStatic
  static void storeEmail(UUID personId, String email) {
    new QDbPerson().id.eq(personId).asUpdate().set("email", email).update()
  }
}
