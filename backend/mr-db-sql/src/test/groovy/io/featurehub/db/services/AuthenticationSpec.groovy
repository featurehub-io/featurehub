package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.ebean.DB
import io.ebean.DatabaseFactory
import io.ebean.config.DatabaseConfig
import io.featurehub.db.api.DBLoginSession
import io.featurehub.db.api.Opts
import io.featurehub.db.password.PasswordSalter
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.app.db.utils.UUIDIdGenerator
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.ApplicationGroupRole
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.Portfolio
import jakarta.persistence.PersistenceException
import org.apache.commons.lang3.RandomStringUtils
import spock.lang.Shared

import javax.sql.DataSource
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.SQLException
import java.time.Instant
import java.time.temporal.ChronoField

class AuthenticationSpec extends BaseSpec {
  @Shared AuthenticationSqlApi auth
  @Shared PersonSqlApi personApi
  @Shared ApplicationSqlApi appApi
  @Shared PortfolioSqlApi portfolioApi


  def setupSpec() {
    baseSetupSpec()
    auth = new AuthenticationSqlApi(convertUtils)
    personApi = new PersonSqlApi(database, convertUtils, archiveStrategy, Mock(InternalGroupSqlApi))
    portfolioApi = new PortfolioSqlApi(database, convertUtils, archiveStrategy)
    appApi = new ApplicationSqlApi(convertUtils, Mock(CacheSource), archiveStrategy, Mock(InternalFeatureApi))
  }

  def "I should be able to register a new user"() {
    when: "i register"
      personApi.create('william@featurehub.io', "William", null)
      Person person = auth.register("william", "william@featurehub.io", "yacht", null)
    then:
      person.id
      person.name == "william"
      person.email == "william@featurehub.io"
      !person.passwordRequiresReset
  }

  def "I should be able to invalidate a user and their login token should not longer be valid"() {
    given: "i register a new user"
      def email = "${RandomStringUtils.randomAlphabetic(10)}@mailinator.com"
      personApi.create(email, email, null)
      Person person = auth.register(email, email, "yacht", null)
    when: "i create a session"
      def token = RandomStringUtils.randomAlphabetic(20)
      def session = auth.createSession(new DBLoginSession(person, token, Instant.now()))
    then: "the session is valid"
      auth.findSession(token) != null
    when: "i delete person"
      def couldDelete = personApi.delete(email, true)
    then: "the session is no longer valid"
      couldDelete
      auth.findSession(token) == null
  }

  def "a login with the old password while it is being reset waits for the reset, and is refused"() {
    given:
      def email = "${RandomStringUtils.randomAlphabetic(10)}@mailinator.com".toString()
      personApi.create(email, email, null)
      def ling = auth.register('Ling', email, 'keep-silent', null)
    when: "the reset has been made but isn't committed yet"
      def login
      def tx = database.beginTransaction()
      try {
        auth.resetPassword(ling.id.id, 'always-wonder', superuser, false)
        login = LockWaits.race(database, { auth.login(email, 'keep-silent') })
      } finally {
        tx.end()
      }
    then:
      login.waited
      login.error == null
      login.value == null
    and: "the temporary password still works, and says it must be replaced"
      auth.login(email, 'always-wonder').passwordRequiresReset
  }

  def "I should be able to invalidate a user and not log in as them again"() {
    given: "i register"
      def email = "seth@featurehub.io"
      personApi.create(email, email, null)
      Person person = auth.register(email, email, "yacht", null)
    and:
      def l = auth.login(email, "yacht")
    when:
      def couldDelete = personApi.delete(email, true)
    then:
      l != null
      couldDelete
      auth.login(email, "yacht") == null
  }

  def "I cannot register twice"() {
    when: "i register"
      personApi.create('william-double-reg@featurehub.io', "William", null)
      Person person = auth.register("william", "william-double-reg@featurehub.io", "yacht", null)
    and: "i try again"
      Person person2 = auth.register("william", "william-double-reg@featurehub.io", "yacht", null)
    then:
      person != null
      person2 == null
  }

  def "I should be able to login"() {
    given: "i register"
      personApi.create('william1@featurehub.io', "William", null)
      Person person = auth.register("william", "william1@featurehub.io", "bathroom", null)
    when: "i login"
      Person loginPerson = auth.login("william1@featurehub.io", "bathroom")
    then:
      loginPerson
  }

  def "two logins at the same time both succeed"() {
    given: "a person who can log in"
      personApi.create('lingling-twice@featurehub.io', "Lingling Kwong", null)
      auth.register("Lingling Kwong", "lingling-twice@featurehub.io", "kwong-pastry", null)
    and: "two logins have each read the person, so hold the same version of it"
      def first = database.find(DbPerson).where().eq("email", "lingling-twice@featurehub.io").findOne()
      def second = database.find(DbPerson).where().eq("email", "lingling-twice@featurehub.io").findOne()
    when: "both record when the person last logged in"
      auth.updateLastAuthenticated(first, Instant.now())
      auth.updateLastAuthenticated(second, Instant.now())
    then: "neither conflicts, and the person can still log in"
      notThrown(Exception)
      auth.login("lingling-twice@featurehub.io", "kwong-pastry")
      database.find(DbPerson).where().eq("email", "lingling-twice@featurehub.io").findOne().whenLastAuthenticated != null
  }

  def "a password that matched is still the person's until it is changed or reset, and checking doesn't sign them in"() {
    given: "a person signs in with their password"
      personApi.create('orm-fingerprint@featurehub.io', "Orm Kornaphat", null)
      def registered = auth.register("Orm Kornaphat", "orm-fingerprint@featurehub.io", "always-wonder", null)
      def signedIn = auth.loginWithFingerprint("orm-fingerprint@featurehub.io", "always-wonder")
      def lastAuthenticated = database.find(DbPerson, registered.id.id).whenLastAuthenticated
    expect: "the fingerprint isn't the password or its hash"
      signedIn.person.id == registered.id
      !signedIn.fingerprint.contains("always-wonder")
      signedIn.fingerprint != database.find(DbPerson, registered.id.id).password
    and: "unchanged, checking it again doesn't count as signing in"
      auth.passwordUnchanged(registered.id.id, signedIn.fingerprint)
      database.find(DbPerson, registered.id.id).whenLastAuthenticated == lastAuthenticated
      !auth.passwordUnchanged(registered.id.id, "keep-silent")
      !auth.passwordUnchanged(UUID.randomUUID(), signedIn.fingerprint)
      auth.loginWithFingerprint("orm-fingerprint@featurehub.io", "chago") == null
    when: "they change it themselves"
      auth.changePassword(registered.id.id, "always-wonder", "keep-silent")
    then:
      !auth.passwordUnchanged(registered.id.id, signedIn.fingerprint)
    when: "they sign in with the new one, and a superuser then resets it"
      def again = auth.loginWithFingerprint("orm-fingerprint@featurehub.io", "keep-silent")
      auth.resetPassword(registered.id.id, "fiona", superuser, false)
    then:
      !auth.passwordUnchanged(registered.id.id, again.fingerprint)
  }

  def "a password reset to the same password still needs the reset finished, so it no longer counts as unchanged"() {
    given:
      personApi.create('ling-same@featurehub.io', "Lingling Kwong", null)
      def registered = auth.register("Lingling Kwong", "ling-same@featurehub.io", "isaan", null)
      def signedIn = auth.loginWithFingerprint("ling-same@featurehub.io", "isaan")
    when: "a superuser resets it, to the very same password"
      auth.resetPassword(registered.id.id, "isaan", superuser, false)
    then:
      !auth.passwordUnchanged(registered.id.id, signedIn.fingerprint)
  }

  def "I should be able to login and change my password"() {
    given: "i register"
      personApi.create('william4@featurehub.io', "William", null)
      Person person = auth.register("william", "william4@featurehub.io", "bathroom", null)
    and: "i login"
      Person loginPerson = auth.login("william4@featurehub.io", "bathroom")
    when: "i change my password"
      auth.changePassword(loginPerson.id.id, "bathroom", "honey")
    and: "login"
      Person loginPerson2 = auth.login("william4@featurehub.io", "honey")
    then: "i still can"
      loginPerson2
      loginPerson2.id == loginPerson.id
  }

  def "i cannot register with an empty password"() {
    when:
      personApi.create('william-empty-pw@featurehub.io',"William", null)
      Person person = auth.register("william", "william-empty-pw@featurehub.io", "", null)
    then:
      person == null
  }

  def "i cannot change my password to an empty password"() {
    given: "i register"
      personApi.create('william-emptypw-change@featurehub.io', "William", null)
      Person person = auth.register("william", "william-emptypw-change@featurehub.io", "bathroom", null)
    when: "i change my password using the wrong one"
      Person changedPerson = auth.changePassword(person.id.id, "bathroom", "")
    then:
      changedPerson == null
  }

  def "i shouldn't be able to change my password if the old one is wrong"() {
    given: "i register"
      personApi.create('william-badpw@featurehub.io', "William", null)
      Person person = auth.register("william", "william-badpw@featurehub.io", "bathroom", null)
    and: "i login"
      Person loginPerson = auth.login("william-badpw@featurehub.io", "bathroom")
    when: "i change my password using the wrong one"
      Person changedPerson = auth.changePassword(loginPerson.id.id, "yacht", "honey")
    and: "i try and login"
      Person loginPerson2 = auth.login("william-badpw@featurehub.io", "honey")
    then:
      !loginPerson2
      !changedPerson
  }

  def "a superuser can change a person's password"() {
    given: "i register"
      personApi.create('william2@featurehub.io', "William", null)
      Person person = auth.register("william2", "william2@featurehub.io", "yacht", null)
    when: "the super user changes my password"
      Person resetPerson = auth.resetPassword(person.id.id, "honey", superuser, false)
    then:
      resetPerson
      resetPerson.email == 'william2@featurehub.io'
  }

  def "a session from before a superuser resets my password doesn't work, even after I choose a new one"() {
    given: "i register, log in, and have a session"
      personApi.create('lingling-session@featurehub.io', "Lingling", null)
      Person person = auth.register("lingling", "lingling-session@featurehub.io", "kwong pastry", null)
      Person loginPerson = auth.login("lingling-session@featurehub.io", "kwong pastry")
      auth.createSession(new DBLoginSession(loginPerson, 'ling-stolen-session', Instant.now()))
      auth.createSession(new DBLoginSession(superPerson, 'orm-session', Instant.now()))
      assert auth.findSession('ling-stolen-session')
      assert auth.findSession('orm-session')
    when: "a superuser resets my password, and i replace it"
      auth.resetPassword(person.id.id, "always wonder", superuser, false)
      def duringReset = auth.findSession('ling-stolen-session')
      auth.replaceTemporaryPassword(person.id.id, "keep silent")
    then: "my old session is gone, and no one else's is touched"
      duringReset == null
      auth.findSession('ling-stolen-session') == null
      auth.findSession('orm-session')
  }

  def "a newly registered user has forgotten their password"() {
    given: "i register"
      personApi.create('william3@featurehub.io', "William", null)
      Person person = auth.register("william", "william3@featurehub.io", "bathroom", null)
    and: "i login"
      Person loginPerson = auth.login("william3@featurehub.io", "bathroom")
    when: "the super user changes my password"
      auth.resetPassword(person.id.id, "honey", superuser, false)
    and: "i try and login "
      Person newPerson = auth.login("william3@featurehub.io", "honey")
    then: "my password requires resetting"
      newPerson.passwordRequiresReset
  }

  def "a superuser changes my password, i reset it and i can't reset it again"() {
    given: "i register"
      personApi.create('william-temp@featurehub.io', "William", null)
      Person person = auth.register("william", "william-temp@featurehub.io", "bathroom", null)
    and: "the super user changes my password"
      auth.resetPassword(person.id.id, "honey", superuser, false)
    and: "i reset my password"
      auth.replaceTemporaryPassword(person.id.id, "buoy")
    and: "i try and reset it again"
      Person reset = auth.replaceTemporaryPassword(person.id.id, "buoy")
    when: "i login"
      Person newPerson = auth.login("william-temp@featurehub.io", "buoy")
    then: "my password does not require reset"
      !newPerson.passwordRequiresReset
      reset == null
  }

  def "an sso login clears the password reset flag and scrambles the password when asked"() {
    given: "i register and the superuser resets my password"
      personApi.create('sso-scramble@featurehub.io', "William", null)
      Person person = auth.register("william", "sso-scramble@featurehub.io", "bathroom", null)
      auth.resetPassword(person.id.id, "honey", superuser, false)
    when: "i login via sso with password login enabled"
      def cleared = auth.clearPasswordResetAfterSsoLogin(person.id.id, true)
    then: "the flag is cleared and the temporary password no longer works"
      cleared
      !personApi.get(person.id.id, Opts.empty()).passwordRequiresReset
      auth.login("sso-scramble@featurehub.io", "honey") == null
    and: "a second sso login does nothing"
      !auth.clearPasswordResetAfterSsoLogin(person.id.id, true)
  }

  def "an sso login clears the password reset flag and leaves the password alone when not scrambling"() {
    given: "i register and the superuser resets my password"
      personApi.create('sso-noscramble@featurehub.io', "William", null)
      Person person = auth.register("william", "sso-noscramble@featurehub.io", "bathroom", null)
      auth.resetPassword(person.id.id, "honey", superuser, false)
    when: "i login via sso with password login disabled"
      def cleared = auth.clearPasswordResetAfterSsoLogin(person.id.id, false)
    then:
      cleared
      !personApi.get(person.id.id, Opts.empty()).passwordRequiresReset
      !auth.login("sso-noscramble@featurehub.io", "honey").passwordRequiresReset
  }

  def "a person cannot reset their own password"() {
    given: "i register"
      def createdPerson = personApi.create('william-reset@featurehub.io', "William", null)
      Person person = auth.register("william", "william-reset@featurehub.io", "bathroom", null)
    when: "i try and reset my own password"
      Person resetUser = auth.resetPassword(createdPerson.id, "honey", person.id.id, false)
    then: "the system prevents me"
      !resetUser
  }

  def "i cannot reset my password to an empty password"() {
    given: "i register"
      personApi.create('william-reset1@featurehub.io',"William", null)
      Person person = auth.register("william", "william-reset1@featurehub.io", "bathroom", null)
    when: "i try and reset my password to empty"
      Person resetUser = auth.resetPassword(person.id.id, "", superuser, false)
    then: "the system prevents me"
      !resetUser
  }

  def "i can reset another user's password"() {
    given: "i register"
      personApi.create('william-reset2@featurehub.io', "William",superuser)
      personApi.create('william-reset3@featurehub.io', "William",null)
      Person p2 = auth.register("william", "william-reset2@featurehub.io", "bathroom", null)
      Person p3 = auth.register("william", "william-reset3@featurehub.io", "bathroom", null)
    when: "i try and reset their password"
      Person resetUser = auth.resetPassword(p3.id.id, "bath2", superuser, false)
      Person resetUser2 = auth.resetPassword(p2.id.id, "bath2", superuser, false)
    then:
      resetUser
  }

  def "A user who is a portfolio manager gets their application roles when they login"() {
    given: "i register"
      personApi.create('portman26@mailinator.com', "Portman26",superuser)
      Person p2 = auth.register("william", "portman26@mailinator.com", "hooray", null)
    and: "i create a new portfolio"
      Portfolio portfolio1 = portfolioApi.createPortfolio(new CreatePortfolio().name("persontestportfolio"), Opts.empty(), superuser)
    and: "i create an application in that portfolio"
      def app1 = appApi.createApplication(portfolio1.id, new CreateApplication().name("persontest-app1").description("some desc"), superPerson)
    and: "i make the user a portfolio manager"
      def portfolioGroup = groupSqlApi.createGroup(portfolio1.id,
        new CreateGroup().name("admin-group").admin(true)
          .applicationRoles([new ApplicationGroupRole().applicationId(app1.id)
                               .roles([ApplicationRoleType.FEATURE_EDIT])]), superPerson)
      groupSqlApi.addPersonsToGroup(portfolioGroup.id, [p2.id.id], superuser,Opts.empty())
    when: "i login"
      def user = auth.login(p2.email, "hooray")
    then: "i have the application role permission to the portfolio"
      user.groups.find({it.applicationRoles.find({ar -> ar.roles.contains(ApplicationRoleType.FEATURE_EDIT) && ar.applicationId == app1.id})})
  }

  def "We can create a session for a person and then find their session by token"() {
    given: "i register"
      def email = 'portman27@mailinator.com'
      personApi.create(email, "Portman27",superuser)
      Person p2 = auth.register("william", email, "hooray", null)
    and: 'a defined session'
      def originalSession = new DBLoginSession(p2, "token", Instant.now())
    when: 'i create the session'
      def session = auth.createSession(originalSession)
    and: "then find the session"
      def foundSession = auth.findSession(originalSession.token)
    and: "then invalidate the session"
      auth.invalidateSession("token")
      def invalidSession = auth.findSession(originalSession.token)
    then:
      session == originalSession
      foundSession.token == originalSession.token
      foundSession.lastSeen.with(ChronoField.MICRO_OF_SECOND, 0) == originalSession.lastSeen.with(ChronoField.MICRO_OF_SECOND, 0)
      foundSession.person.id.id == p2.id.id
      foundSession.person.email == p2.email
      invalidSession == null
  }

  def "I can't create a session with missing person details"() {
    when: 'i create a session with no token'
      auth.createSession(new DBLoginSession(new Person(id: new PersonId(id: null)), "tok", Instant.now()))
    then:
      thrown IllegalArgumentException
  }

  def "an invalid person will create a null session"() {
    when: 'i create a session with no token'
      def session = auth.createSession(new DBLoginSession(new Person(id: new PersonId(id: UUID.randomUUID())), "tok", Instant.now()))
    then:
      session == null
  }

  def "when i try and reset an expired token that has no token i get no result"() {
    given: "i register"
      def email = 'portman28@mailinator.com'
      personApi.create(email, "Portman28",superuser)
    and: "i register them so their token goes away"
      Person p2 = auth.register("william", email, "hooray", null)
    when: "i try and reset the token"
      def reset = auth.resetExpiredRegistrationToken(email)
    then:
      reset == null
  }

  def "when i try and reset an expired token that has a token we get a new token"() {
    given: "i register"
      def email = 'portman29@mailinator.com'
      def token = personApi.create(email, "Portman29",superuser)
    when: "i try and reset the token"
      def reset = auth.resetExpiredRegistrationToken(email)
    then:
      reset != token.token
  }

  def "when i try and reset an expired token for someone that doesn't exist, i get no result"() {
    when: 'i try and reset the token'
      def reset = auth.resetExpiredRegistrationToken('fred@choppa-chip.com')
    then:
      reset == null
  }

  def "a stray space at login doesn't become part of the password when an old hash is upgraded"() {
    given: "a person whose password was hashed with the old algorithm"
      def email = "${RandomStringUtils.randomAlphabetic(10)}@mailinator.com"
      personApi.create(email, email, null)
      auth.register(email, email, "kwong-pastry", null)
      def dbPerson = database.find(DbPerson).where().eq("email", email.toLowerCase()).findOne()
      dbPerson.password = new PasswordSalter().saltAnyPassword("lingling", "PBKDF2WithHmacSHA1")
      dbPerson.passwordAlgorithm = "PBKDF2WithHmacSHA1"
      database.save(dbPerson)
    when: "they sign in with a trailing space, which matches the trimmed form and upgrades the hash"
      def first = auth.login(email, "lingling ")
    then:
      first != null
      database.find(DbPerson).where().eq("email", email.toLowerCase()).findOne().passwordAlgorithm == DbPerson.DEFAULT_PASSWORD_ALGORITHM
    and: "their password is still the one they set, without the space"
      auth.login(email, "lingling") != null
  }

  /** [source], refusing to lock anything, as a read replica (a Postgres hot standby) does */
  private DataSource replicaOf(DataSource source) {
    def refuse = { String sql ->
      if (sql.toLowerCase().contains('for update')) {
        throw new SQLException('cannot execute SELECT FOR UPDATE in a read-only transaction', '25006')
      }
    }
    def proxy = { Class type, Object target, Closure result ->
      Proxy.newProxyInstance(type.classLoader, [type] as Class[], { p, method, args ->
        if (method.name == 'prepareStatement') refuse(args[0] as String)
        try {
          return result(method.invoke(target, args ?: new Object[0]))
        } catch (InvocationTargetException e) {
          throw e.targetException
        }
      } as InvocationHandler)
    }
    return proxy(DataSource, source, { Object got ->
      got instanceof Connection ? proxy(Connection, got, { it }) : got
    }) as DataSource
  }

  @CompileStatic
  private static void lockOutsideATransaction(String email) {
    new QDbPerson().email.eq(email).forUpdate().findOne()
  }

  def "people can log in when there is a read replica, which can't lock them"() {
    given:
      def email = "${RandomStringUtils.randomAlphabetic(10)}@mailinator.com".toString()
      personApi.create(email, email, null)
      auth.register('Orm', email, 'always-wonder', null)
    and: "a server on the same database, reading from a replica"
      def config = new DatabaseConfig()
      config.name = 'with-replica'
      config.defaultServer = false
      config.register = false
      config.dataSource = database.dataSource()
      config.readOnlyDataSource = replicaOf(database.dataSource())
      config.add(new UUIDIdGenerator())
      def withReplica = DatabaseFactory.create(config)
      DB.mock(withReplica.name(), withReplica, true)
    when: "something is locked outside a transaction"
      lockOutsideATransaction(email.toLowerCase())
    then: "the replica refuses"
      thrown(PersistenceException)
    when:
      def orm = auth.login(email, 'always-wonder')
    then:
      orm.name == 'Orm'
      auth.login(email, 'keep-silent') == null
    cleanup:
      DB.mock(database.name(), database, true)
  }
}
