package io.featurehub.db.services


import io.ebean.test.LoggedSql
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.Opts
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.DbEnvironment
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.*
import org.apache.commons.lang3.RandomStringUtils

import java.time.LocalDateTime

class Environment2Spec extends Base2Spec {
  PersonSqlApi personSqlApi
  DbPortfolio portfolio1
  DbPortfolio portfolio2
  ApplicationSqlApi appApi
  EnvironmentSqlApi envApi
  Application app1
  Application app2
  Application appTreeEnvs
  Group groupInPortfolio1
  CacheSource cacheSource
  FeatureMessagingPublisher featureMessagingPublisher

  def setup() {
    db.currentTransaction().commitAndContinue()
    personSqlApi = new PersonSqlApi(db, convertUtils, archiveStrategy, Mock(InternalGroupSqlApi))
    cacheSource = Mock()
    featureMessagingPublisher = Mock()

    appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, Mock(InternalFeatureApi))
    envApi = new EnvironmentSqlApi(db, convertUtils, cacheSource, archiveStrategy,
      new InternalFeatureSqlApi(convertUtils,cacheSource,featureMessagingPublisher), Mock(WebhookEncryptionService))

    // now set up the environments we need
    DbOrganization organization = Finder.findDbOrganization()
    portfolio1 = new DbPortfolio.Builder().name(RandomStringUtils.randomAlphabetic(8) + "p1-app-1-env1").whoCreated(dbSuperPerson).organization(organization).build()
    db.save(portfolio1)
    portfolio2 = new DbPortfolio.Builder().name(RandomStringUtils.randomAlphabetic(8) + "p1-app-2-env1").whoCreated(dbSuperPerson).organization(organization).build()
    db.save(portfolio2)

    // create the portfolio group
    groupInPortfolio1 = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("p1-app-1-env1-portfolio-group").admin(true), superPerson)
    groupSqlApi.addPersonsToGroup(groupInPortfolio1.id, [superPerson.id.id], superuser, Opts.empty())

    app1 = appApi.createApplication(portfolio1.id, new CreateApplication().description("x").name('app-1-env'), superPerson)
    assert app1 != null && app1.id != null
    app2 = appApi.createApplication(portfolio2.id, new CreateApplication().description("x").name('app-2-env'), superPerson)
    assert app2 != null
    appTreeEnvs = appApi.createApplication(portfolio2.id, new CreateApplication().description("x").name('app-tree-env'), superPerson)
    assert appTreeEnvs != null
    if (db.currentTransaction() != null && db.currentTransaction().active) {
      db.currentTransaction().commitAndContinue()
    }
  }

  def "a member reads their portfolio's environments without a select distinct, which Oracle refuses for the infos"() {
    given: "someone in two groups of the first portfolio, and in none of the second's"
      def person = new DbPerson.Builder().email("ormkorn-${RandomStringUtils.randomAlphabetic(8)}@featurehub.io").name("Orm").build()
      db.save(person)
      def orm = convertUtils.toPerson(person)
      ["isaan", "kohn kaen"].each {
        def group = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name(it), superPerson)
        groupSqlApi.addPersonsToGroup(group.id, [orm.id.id], superuser, Opts.empty())
      }
      def mine = envApi.create(new CreateEnvironment().name("always wonder").description("x"), app1.id, superPerson)
      def notMine = envApi.create(new CreateEnvironment().name("keep silent").description("x"), app2.id, superPerson)
    when:
      LoggedSql.start()
      def got = envApi.get(mine.id, Opts.empty(), orm)
      def found = envApi.search(app1.id, "always", EnvironmentSortOrder.ASC, Opts.empty(), orm)
      def notGot = envApi.get(notMine.id, Opts.empty(), orm)
      def notFound = envApi.search(app2.id, "keep", EnvironmentSortOrder.ASC, Opts.empty(), orm)
      def sql = LoggedSql.stop()
    then:
      got.id == mine.id
      found*.id == [mine.id]
      notGot == null
      notFound == []
      sql.any { it.contains("t0.m_env_inf") }
      sql.findAll { it.contains("t0.m_env_inf") && it.split(" from ")[0].contains("distinct") } == []
  }

  def "i can create, find and then update an existing environment"() {
    when: "i create a new environment"
      Environment e = envApi.create(new CreateEnvironment().name("env-1-app1").description("desc app 1 env 1"), app1.id, superPerson)
      List<Environment> createSearch = envApi.search(app1.id, e.name, EnvironmentSortOrder.ASC, Opts.empty(), superPerson)
      Environment eGet = envApi.get(e.id, Opts.empty(), superPerson)
    then:
      e != null
      createSearch.size() == 1
      createSearch[0].name == e.name
    when:
      def originalEnv = envApi.get(e.id, Opts.empty(), superPerson)
      Environment u = envApi.update(e.id, originalEnv.name("env-1-app-1 update").description("new desc"), Opts.empty(), superPerson)
      List<Environment> updateSearch = envApi.search(app1.id, u.name, EnvironmentSortOrder.ASC, Opts.empty(), superPerson)
      Environment uGet = envApi.get(e.id, Opts.empty(), superPerson)
    then:
      eGet != null
      eGet.name == e.name
      eGet.description == e.description
      u != null
      updateSearch.size() == 1
      updateSearch[0].name == u.name
      uGet != null
      uGet.name == u.name
      uGet.description == u.description
    when:
      def newUpdate = envApi.update(app1.id, new UpdateEnvironmentV2().id(uGet.id).version(uGet.version).environmentInfo(["hello": "there"]), Opts.opts(FillOpts.Details), superPerson)
    then:
      newUpdate.environmentInfo["hello"] == "there"
    when:
      def notValidUpdate = envApi.update(UUID.randomUUID(), new UpdateEnvironmentV2().id(uGet.id).version(uGet.version), Opts.empty(), superPerson)
    then:
      notValidUpdate == null
    when:
      boolean success = envApi.delete(u.id)
      List<Environment> deleteSearch = envApi.search(app1.id, u.name, EnvironmentSortOrder.ASC, Opts.empty(), superPerson)
    then:
      success
      deleteSearch.size() == 0
  }

  def "i cannot create environments with duplicate names in the same application"() {
    when: "i create a new environment"
      envApi.create(new CreateEnvironment().name("env-1-app1-dupe1").description("desc app 1 env 1"), app1.id, superPerson)
    and: "i create another with the same name"
      envApi.create(new CreateEnvironment().name("env-1-app1-dupe1").description("desc app 1 env 1"), app1.id, superPerson)
    then:
      thrown EnvironmentApi.DuplicateEnvironmentException
  }

  def "I can create environments with the same name in different applications"() {
    when: "i create a new environment"
      Environment e = envApi.create(new CreateEnvironment().name("env-1-app1-dupe3").description("desc app 1 env 1"), app1.id, superPerson)
    and: "i create another with the same name"
      Environment e2 = envApi.create(new CreateEnvironment().name("env-1-app1-dupe3").description("desc app 1 env 1"), app2.id, superPerson)
    then:
      envApi.get(e.id, Opts.empty(), superPerson) != null
      envApi.get(e2.id, Opts.empty(), superPerson) != null
  }



  def "I create two environments and they both get unpublished when I asked them to be"() {
    given: "I create two environments"
      def e1 = envApi.create(new CreateEnvironment().name("env-1").description("env 1"), app1.id, superPerson)
      def e2 = envApi.create(new CreateEnvironment().name("env-2").description("env 1"), app1.id, superPerson)
    when: "I unpublished them"
      envApi.unpublishEnvironments(app1.id,  null)
    then:
      1 * cacheSource.deleteEnvironment({ UUID id -> id == e1.id })
      1 * cacheSource.deleteEnvironment({ UUID id -> id == e2.id })
      StaticQueries.environment(e1.id).whenUnpublished != null
      StaticQueries.environment(e2.id).whenUnpublished != null
  }

  def "I create two environments and I unpublish only one of them"() {
    given: "I create two environments"
      def e1 = envApi.create(new CreateEnvironment().name("env-1").description("env 1"), app1.id, superPerson)
      def e2 = envApi.create(new CreateEnvironment().name("env-2").description("env 1"), app1.id, superPerson)
    when: "I unpublished them"
      envApi.unpublishEnvironments(app1.id,  [e1.id])
    then:
      1 * cacheSource.deleteEnvironment({ UUID id -> id == e1.id })
      0 * cacheSource.deleteEnvironment({ UUID id -> id == e2.id })
      StaticQueries.environment(e1.id).whenUnpublished != null
      StaticQueries.environment(e2.id).whenUnpublished == null
  }


  def "i cannot create two differently named environments and then update them to have the same name"() {
    when: "i create a new environment"
      envApi.create(new CreateEnvironment().name("env-1-app1-dupe1").description("desc app 1 env 1"), app1.id, superPerson)
    and: "i create another with the different name"
      Environment e2 = envApi.create(new CreateEnvironment().name("env-1-app1-dupe2").description("desc app 1 env 1"), app1.id, superPerson)
    and: "then update it to be the same name"
      e2.name("env-1-app1-dupe1")
      envApi.update(e2.id, e2, Opts.empty(), superPerson)
    then:
      thrown EnvironmentApi.DuplicateEnvironmentException
  }

  def "i can create several environments and update them to move them around in the tree"() {
    given: "i create five new environments in a tree"
      List<Environment> envs = []
      envs.add(envApi.create(new CreateEnvironment().name("env-1-prior-id").description("1"), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-2-prior-id").description("2").priorEnvironmentId(envs[0].id), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-3-prior-id").description("3").priorEnvironmentId(envs[1].id), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-4-prior-id").description("4").priorEnvironmentId(envs[2].id), appTreeEnvs.id, superPerson))  // envs[3]
      envs.add(envApi.create(new CreateEnvironment().name("env-5-prior-id").description("5").priorEnvironmentId(envs[3].id), appTreeEnvs.id, superPerson))  // envs[4]
    and:
      def myApp = appApi.getApplication(appTreeEnvs.id, Opts.opts(FillOpts.Environments))
    when: "i change the order around"
      envs[3] = envApi.update(envs[3].id, envs[3].priorEnvironmentId(envs[4].id), Opts.empty(), superPerson)
      envs[4] = envApi.get(envs[4].id, Opts.empty(), superPerson)
    and:
      def myApp2 = appApi.getApplication(appTreeEnvs.id, Opts.opts(FillOpts.Environments))
    then:
      myApp.environments.find({it.name == 'env-3-prior-id'}).priorEnvironmentId == myApp.environments.find({it.name == 'env-2-prior-id'}).id
      myApp2.environments.find({it.name == 'env-4-prior-id'}).priorEnvironmentId == myApp.environments.find({it.name == 'env-5-prior-id'}).id
      myApp2.environments.find({it.name == 'env-5-prior-id'}).priorEnvironmentId == myApp.environments.find({it.name == 'env-3-prior-id'}).id
  }

  def "renaming an environment, or changing its settings, keeps its place in the order"() {
    given: "production, then isaan after it, then lanna after isaan"
      def suffix = RandomStringUtils.randomAlphabetic(6)
      def app = appTreeEnvs
      def production = envApi.create(new CreateEnvironment().name("production-${suffix}").description("p"), app.id, superPerson)
      def isaan = envApi.create(new CreateEnvironment().name("isaan-${suffix}").description("i").priorEnvironmentId(production.id), app.id, superPerson)
      def lanna = envApi.create(new CreateEnvironment().name("lanna-${suffix}").description("l").priorEnvironmentId(isaan.id), app.id, superPerson)
    when: "isaan is renamed without saying where it goes, as the admin app does"
      def renamed = envApi.update(app.id, new UpdateEnvironmentV2().id(isaan.id).version(isaan.version).name("khon kaen-${suffix}"), Opts.empty(), superPerson)
    and: "lanna's settings are changed the older way, also without saying where it goes"
      def changed = envApi.updateEnvironment(lanna.id, new UpdateEnvironment().version(lanna.version)
        .environmentInfo(["pollInterval": "60"]), Opts.empty(), superPerson)
    then:
      renamed.name == "khon kaen-${suffix}"
      renamed.priorEnvironmentId == production.id
      changed.priorEnvironmentId == isaan.id
      envApi.get(production.id, Opts.empty(), superPerson).priorEnvironmentId == null
    when: "an update does say where it goes"
      def moved = envApi.update(app.id, new UpdateEnvironmentV2().id(lanna.id).version(changed.version).priorEnvironmentId(production.id), Opts.empty(), superPerson)
    then: "it moves"
      moved.priorEnvironmentId == production.id
  }

  def "an update cannot put an environment after itself, or after one that is not a live environment of its application"() {
    given: "production, then isaan after it, in one application, and chago in another"
      def suffix = RandomStringUtils.randomAlphabetic(6)
      def production = envApi.create(new CreateEnvironment().name("production-${suffix}").description("p"), appTreeEnvs.id, superPerson)
      def isaan = envApi.create(new CreateEnvironment().name("isaan-${suffix}").description("i").priorEnvironmentId(production.id), appTreeEnvs.id, superPerson)
      def chago = envApi.create(new CreateEnvironment().name("chago-${suffix}").description("c"), app1.id, superPerson)
    and: "a deleted environment of the same application"
      def juad = envApi.create(new CreateEnvironment().name("juad-${suffix}").description("j"), appTreeEnvs.id, superPerson)
      envApi.delete(juad.id)
    when: "isaan is put after each of them, both ways of updating it"
      def refusedV2 = []
      def refusedV1 = []
      def priors = [isaan.id, chago.id, juad.id, UUID.randomUUID()]
      priors.each { prior ->
        try {
          envApi.update(appTreeEnvs.id, new UpdateEnvironmentV2().id(isaan.id).version(isaan.version).priorEnvironmentId(prior), Opts.empty(), superPerson)
        } catch (EnvironmentApi.InvalidEnvironmentChangeException ignored) {
          refusedV2 << prior
        }
        try {
          envApi.updateEnvironment(isaan.id, new UpdateEnvironment().version(isaan.version).priorEnvironmentId(prior), Opts.empty(), superPerson)
        } catch (EnvironmentApi.InvalidEnvironmentChangeException ignored) {
          refusedV1 << prior
        }
      }
    then: "every one is refused, and isaan stays after production"
      refusedV2 == priors
      refusedV1 == priors
      def after = envApi.get(isaan.id, Opts.empty(), superPerson)
      after.priorEnvironmentId == production.id
      after.version == isaan.version
  }

  def "an environment's own prior is accepted unchanged, even if it is no longer a live environment"() {
    given: "kohn kaen, then omu after it"
      def suffix = RandomStringUtils.randomAlphabetic(6)
      def kohnKaen = envApi.create(new CreateEnvironment().name("kohn-kaen-${suffix}").description("k"), appTreeEnvs.id, superPerson)
      def omu = envApi.create(new CreateEnvironment().name("omu-${suffix}").description("o").priorEnvironmentId(kohnKaen.id), appTreeEnvs.id, superPerson)
    and: "kohn kaen is archived without omu being moved, as old data may have it"
      def stored = db.find(DbEnvironment, kohnKaen.id)
      stored.whenArchived = LocalDateTime.now()
      db.save(stored)
    when: "omu is updated as it was read, with only its description changed"
      def read = envApi.get(omu.id, Opts.empty(), superPerson)
      def updated = envApi.update(omu.id, read.description("always wonder"), Opts.empty(), superPerson)
    then: "the update is accepted, and omu still comes after kohn kaen"
      updated.priorEnvironmentId == kohnKaen.id
      db.find(DbEnvironment, omu.id).description == "always wonder"
  }

  def "i can create two environments and cannot create a circular link on update"() {
    given: "i create five new environments in a tree"
      List<Environment> envs = []
      envs.add(envApi.create(new CreateEnvironment().name("env-1-prior-7").description("1"), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-2-prior-7").description("2").priorEnvironmentId(envs[0].id), appTreeEnvs.id, superPerson))
    when: "i set the environments to point to each other"
      envs[0].priorEnvironmentId = envs[1].id
      envs[1].priorEnvironmentId = envs[0].id
      def result = envApi.setOrdering(appTreeEnvs, envs)
    then:
      result == null
  }

  def "if i have only one environment, ordering is ignored"() {
    given: "i create a single environment"
      List<Environment> envs = []
      envs.add(envApi.create(new CreateEnvironment().name("env-single-prior-0").description("1"), appTreeEnvs.id, superPerson))
    when:
      def result = envApi.setOrdering(appTreeEnvs, envs)
    then:
      result == envs
  }

  def "if have two environments, with the 2nd pointing at 1st, and then delete 1st, 2nd should no longer point to 1st"() {
    given: "i create five new environments in a tree"
      List<Environment> envs = []
      def original = envApi.create(new CreateEnvironment().name("env-1-prior-7").description("1"), appTreeEnvs.id, superPerson)
      envs.add(envApi.create(new CreateEnvironment().name("env-2-prior-7").description("2").priorEnvironmentId(original.id), appTreeEnvs.id, superPerson))
    when: "i delete the original"
      envApi.delete(original.id)
    then:
      envApi.get(envs[0].id, Opts.empty(), superPerson).priorEnvironmentId == null
  }

  def "if i have 3 environments in order and delete the one in the middle, the last one now points to the 1st one"() {
    given: "i have 3 environments"
      List<Environment> envs = []
      envs.add(envApi.create(new CreateEnvironment().name("env-1-prior-7").description("1"), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-2-prior-7").description("2").priorEnvironmentId(envs[0].id), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-3-prior-7").description("3").priorEnvironmentId(envs[1].id), appTreeEnvs.id, superPerson))
    when: "i delete environment 2"
      envApi.delete(envs[1].id)
    then:
      envApi.get(envs[2].id, Opts.empty(), superPerson).priorEnvironmentId == envs[0].id
  }


  def "if have one environments and one deleted environment, i cannot reorder a deleted environment"() {
    given: "i create five new environments in a tree"
      List<Environment> envs = []
      envs.add(envApi.create(new CreateEnvironment().name("env-1-prior-7").description("1"), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-2-prior-7").description("2").priorEnvironmentId(envs[0].id), appTreeEnvs.id, superPerson))
      envApi.delete(envs[1].id)
      envs[1] = envApi.get(envs[1].id, Opts.empty(), superPerson)  // update the version no.
    when: "i set the environments to point correctly"
      envs[0].priorEnvironmentId = null
      envs[1].priorEnvironmentId = envs[0].id
      def result = envApi.setOrdering(appTreeEnvs, envs)
    then:
      result == null
  }

  def "i have one deleted environment, and two envs which i try and reorder, the result should be 2 environments"() {
    given: "i create five new environments in a tree"
      List<Environment> envs = []
      envs.add(envApi.create(new CreateEnvironment().name("env-1-prior-7").description("1"), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-2-prior-7").description("2").priorEnvironmentId(envs[0].id), appTreeEnvs.id, superPerson))
      def delEnv = envApi.create(new CreateEnvironment().name("env-3-prior-7").description("2").priorEnvironmentId(envs[1].id), appTreeEnvs.id, superPerson)
      envApi.delete(delEnv.id)
    when: "i set the environments to point correctly"
      envs[0].priorEnvironmentId = null
      envs[1].priorEnvironmentId = envs[0].id
      def result = envApi.setOrdering(appTreeEnvs, envs)
    then:
      result.size() == 2
  }

  def "i can create three environments and use set order and then reset them to empty"() {
    given: "i create five new environments in a tree"
      List<Environment> envs = []
      envs.add(envApi.create(new CreateEnvironment().name("env-1-prior-8").description("1"), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-2-prior-8").description("2"), appTreeEnvs.id, superPerson))
      envs.add(envApi.create(new CreateEnvironment().name("env-3-prior-8").description("3"), appTreeEnvs.id, superPerson))
    when: "i set the environments to point to each other"
      envs[0].priorEnvironmentId = null
      envs[1].priorEnvironmentId = envs[0].id
      envs[2].priorEnvironmentId = envs[1].id
      def result = envApi.setOrdering(appTreeEnvs, envs)
    and: "then set them to null and save them again"
      result.each { e -> e.priorEnvironmentId = null }
      def result2 = envApi.setOrdering(appTreeEnvs, result)
    then:
      result.size() == 3
      result2.find({e -> e.priorEnvironmentId != null}) == null
  }

  String name() {
    return RandomStringUtils.randomNumeric(10)
  }

  def "a new person added to the portfolio admin group has access to all environments for feature history"() {
    given: "i have an average joe"
      def averageJoe = new DbPerson.Builder().email("${name()}@featurehub.io").name(name()).build()
      db.save(averageJoe)
      def averageJoeMemberOfPortfolio1 = convertUtils.toPerson(averageJoe)
    and: "i create a general (non-admin) portfolio group"
      groupSqlApi.addPersonsToGroup(groupInPortfolio1.id, [averageJoeMemberOfPortfolio1.id.id], superuser,Opts.empty())
    when: 'i ask for environment access'
      def averageJoAccess = envApi.getEnvironmentsUserCanAccess(app1.id, averageJoe.id)
    then:
      averageJoAccess.size() == 0
      convertUtils.isPersonApplicationAdmin(averageJoe.id, app1.id)
  }

  def "a new person in a new group that is not attached to environments has no roles, changing to reflects the new roles, admin always has all roles"() {
    given: "i have an average joe"
      def averageJoe = new DbPerson.Builder().email("averagejoe-env-1@featurehub.io").name("Average Joe").build()
      db.save(averageJoe)
      def averageJoeMemberOfPortfolio1 = convertUtils.toPerson(averageJoe)
    and: "i create a general (non-admin) portfolio group"
      groupInPortfolio1 = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("envspec-p1-plain-portfolio-group"), superPerson)
      groupSqlApi.addPersonsToGroup(groupInPortfolio1.id, [averageJoeMemberOfPortfolio1.id.id], superuser,Opts.empty())
    and: "i have an environment"
      def env = envApi.create(new CreateEnvironment().name("env-1-perm-1").description("1"), app1.id, superPerson)
    when: "i find out of the superuser has permissions to the environment"
      def supEnvAccess = envApi.getEnvironmentsUserCanAccess(app1.id, superPerson.id.id)
      def averageJoAccess = envApi.getEnvironmentsUserCanAccess(app1.id, averageJoe.id)
      def appPermsSuperuser = appApi.findApplicationPermissions(app1.id, superPerson.id.id)
      def appPermsJoe = appApi.findApplicationPermissions(app1.id, averageJoe.id)
    then:
      supEnvAccess.size() == 0 // i.e. everything
      !convertUtils.isPersonApplicationAdmin(averageJoe.id, app1.id)
      averageJoAccess == null // i.e. nothing
      appPermsSuperuser.applicationRoles == ApplicationRoleType.values().toList()
      appPermsJoe.applicationRoles.isEmpty()
    when: "i ask for the roles"
      def permsAverageJoe = envApi.personRoles(averageJoeMemberOfPortfolio1, env.id)
      def permsWhenSuperAdmin = envApi.personRoles(superPerson, env.id)
    and: "I change the perms for the environment"
      def g = groupSqlApi.getGroup(groupInPortfolio1.id, Opts.opts(FillOpts.Members), superPerson)
//      g.members.add(averageJoeMemberOfPortfolio1)
      g.environmentRoles.add(new EnvironmentGroupRole().environmentId(env.id).roles([RoleType.CHANGE_VALUE]))
      groupSqlApi.updateGroup(g.id, new UpdateGroup().version(g.version).environmentRoles(g.environmentRoles), null, false, true, superuser, Opts.empty())
      def permsAverageJoeAfterAddingPerms = envApi.personRoles(averageJoeMemberOfPortfolio1, env.id)
      def permsAdmin = envApi.personRoles(superPerson, env.id)
      appPermsJoe = appApi.findApplicationPermissions(app1.id, averageJoe.id)
    then:
      permsAverageJoe.environmentRoles.isEmpty()
      permsAverageJoe.applicationRoles.isEmpty()
      permsAverageJoeAfterAddingPerms.applicationRoles.isEmpty()
      permsAverageJoeAfterAddingPerms.environmentRoles.containsAll([RoleType.CHANGE_VALUE, RoleType.READ])
      permsAdmin.applicationRoles.containsAll([ApplicationRoleType.FEATURE_CREATE, ApplicationRoleType.FEATURE_EDIT_AND_DELETE])
      permsAdmin.environmentRoles.containsAll(RoleType.values() as List)
      permsWhenSuperAdmin.applicationRoles.containsAll([ApplicationRoleType.FEATURE_CREATE, ApplicationRoleType.FEATURE_EDIT_AND_DELETE])
      permsWhenSuperAdmin.environmentRoles.containsAll(RoleType.values() as List)
      appPermsJoe.applicationRoles.isEmpty()
      appPermsJoe.environments.find({it.id == env.id})
      appPermsJoe.environments.find({it.id == env.id}).name == "env-1-perm-1"
      appPermsJoe.environments.find({it.id == env.id}).roles.containsAll([RoleType.CHANGE_VALUE, RoleType.READ])
    when: "I make average joe a feature creator"
      g = groupSqlApi.getGroup(groupInPortfolio1.id, Opts.opts(FillOpts.Acls), superPerson)
      g.applicationRoles.add(new ApplicationGroupRole().applicationId(app1.id).roles([ApplicationRoleType.FEATURE_CREATE]))
      def permsAverageJoeAfterAdminOfApp1 = groupSqlApi.updateGroup(g.id, new UpdateGroup().version(g.version).applicationRoles(g.applicationRoles), app1.id, true, false, superuser, Opts.opts(FillOpts.Acls))
      averageJoAccess = envApi.getEnvironmentsUserCanAccess(app1.id, averageJoe.id)
      appPermsJoe = appApi.findApplicationPermissions(app1.id, averageJoe.id)
    then: "the permissions to the portfolio are empty"
      permsAverageJoeAfterAdminOfApp1.applicationRoles.collect({it.roles}).flatten().containsAll([ApplicationRoleType.FEATURE_CREATE])
      averageJoAccess.size() == 1
      appPermsJoe.applicationRoles.containsAll([ApplicationRoleType.FEATURE_CREATE])
  }

  def "a deleted group no longer gives its members access to its environments"() {
    given: "a person in two plain groups"
      def kornaphat = new DbPerson.Builder().email("kornaphat-${name()}@featurehub.io").name("Kornaphat").build()
      db.save(kornaphat)
      def orm = convertUtils.toPerson(kornaphat)
      def omu = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("omu-${name()}"), superPerson)
      def isaan = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("isaan-${name()}"), superPerson)
      groupSqlApi.addPersonsToGroup(omu.id, [orm.id.id], superuser, Opts.empty())
      groupSqlApi.addPersonsToGroup(isaan.id, [orm.id.id], superuser, Opts.empty())
    and: "a group they aren't in"
      def kohnKaen = groupSqlApi.createGroup(portfolio1.id, new CreateGroup().name("kohn-kaen-${name()}"), superPerson)
    and: "omu and kohn kaen can read one environment, and isaan another"
      def tofu = envApi.create(new CreateEnvironment().name("tofu-${name()}").description("1"), app1.id, superPerson)
      def juad = envApi.create(new CreateEnvironment().name("juad-${name()}").description("2"), app1.id, superPerson)
      [(omu.id): tofu.id, (kohnKaen.id): tofu.id, (isaan.id): juad.id].each { gid, eid ->
        def g = groupSqlApi.getGroup(gid, Opts.opts(FillOpts.Acls), superPerson)
        g.environmentRoles.add(new EnvironmentGroupRole().environmentId(eid).roles([RoleType.READ]))
        groupSqlApi.updateGroup(g.id, new UpdateGroup().version(g.version).environmentRoles(g.environmentRoles), null, false, true, superuser, Opts.empty())
      }
    expect:
      envApi.getEnvironmentsUserCanAccess(app1.id, kornaphat.id).toSet() == [tofu.id, juad.id].toSet()
    when: "omu is deleted"
      groupSqlApi.deleteGroup(omu.id)
    then: "only isaan's environment is left: kohn kaen still reads the other one, but they aren't in it"
      envApi.getEnvironmentsUserCanAccess(app1.id, kornaphat.id) == [juad.id]
    when: "isaan is deleted too"
      groupSqlApi.deleteGroup(isaan.id)
    then: "they can access nothing"
      envApi.getEnvironmentsUserCanAccess(app1.id, kornaphat.id) == null
  }

  def "i create an environment and update it using the update2"() {
    given:
      def envInfo = ['cacheControl': 'private, none', 'webhookUrl': 'https://blah']
      def envInfoExtra = ['mgmt.my.server': '2']
      envInfoExtra.putAll(envInfo)
      def env = envApi.create(new CreateEnvironment().name("env-update2").description("1")
        .environmentInfo(envInfoExtra), appTreeEnvs.id, superPerson)
    when: "i update it"
      def upd1 = envApi.updateEnvironment(env.id, new UpdateEnvironment().version(env.version).description("2"), Opts.opts(FillOpts.Details), superPerson)
    and: "i set the env vars"
      def upd2EnvInfo = ['info': 'i-want']
      def upd2 = envApi.updateEnvironment(env.id, new UpdateEnvironment().version(upd1.version).environmentInfo(upd2EnvInfo), Opts.opts(FillOpts.Details), superPerson)
    and: "i include management env info"
      def upd3EnvInfo = ['mgmt.server.derver': '1', 'cacheControl': 'nostore']
      def upd3 = envApi.updateEnvironment(env.id, new UpdateEnvironment().version(upd2.version).environmentInfo(upd3EnvInfo), Opts.opts(FillOpts.Details), superPerson)
    then:
      env.name == 'env-update2'
      upd1.description == '2'
      upd1.name == 'env-update2'
      upd1.environmentInfo == envInfo
      upd2.environmentInfo == upd2EnvInfo
      upd2.description == '2'
      upd3.environmentInfo != upd3EnvInfo
      upd3.environmentInfo['cacheControl'] == 'nostore'
  }
}
