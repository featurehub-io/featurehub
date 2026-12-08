package io.featurehub.edge.db.sql

import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.DbServiceAccount
import io.featurehub.db.model.DbServiceAccountEnvironment
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.publish.CommonCacheGenerator
import io.featurehub.db.publish.FeatureModelWalker
import io.featurehub.db.services.ConvertUtils
import io.featurehub.db.test.DbSpecification
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RoleType

class DbDachaSqlApiSpec extends DbSpecification {
  DbDachaSqlApi api
  DbOrganization org
  DbPortfolio portfolio
  DbApplication app
  DbEnvironment env
  DbPerson person
  DbServiceAccount sa
  DbApplicationFeature pastry
  DbApplicationFeature tofu
  String serverKey
  String clientKey

  def setup() {
    CacheSourceFeatureGroupApi featureGroups = Stub() {
      collectStrategiesFromGroupsForEnvironment(_) >> [:]
      collectStrategiesFromGroupsForEnvironmentFeature(_, _) >> []
    }
    CommonCacheGenerator cacheGenerator = Stub() {
      collectCombinedRolloutStrategies(_, _) >> []
    }
    api = new DbDachaSqlApi(featureGroups, Mock(FeatureModelWalker), cacheGenerator, new ConvertUtils(Mock(WebhookEncryptionService)))

    def suffix = UUID.randomUUID().toString().substring(0, 8)
    person = new DbPerson.Builder().email("ling-${suffix}@omu.co".toString()).name('lingling kwong').build()
    db.save(person)
    org = new DbOrganization.Builder().name("omu&co-${suffix}".toString()).build()
    db.save(org)
    portfolio = new DbPortfolio.Builder().name("ormkorn-${suffix}".toString()).organization(org).whoCreated(person).build()
    db.save(portfolio)
    app = new DbApplication.Builder().name('always-wonder').portfolio(portfolio).whoCreated(person).build()
    db.save(app)
    env = new DbEnvironment.Builder().name('isaan').parentApplication(app).whoCreated(person)
      .userEnvironmentInfo(['pollInterval': '30', 'cacheControl': 'max-age=5', 'chago': 'user']).build()
    env.managementEnvironmentInfo = ['mgmt.cacheControl': 'no-store', 'chago': 'mgmt']
    db.save(env)

    serverKey = "kornaphat-${suffix}".toString()
    clientKey = "kornaphat-${suffix}*client".toString()
    sa = new DbServiceAccount(person, person, "sirilak-${suffix}".toString(), null, serverKey, clientKey, portfolio)
    db.save(sa)

    pastry = new DbApplicationFeature.Builder().key('kwong_pastry').name('kwong pastry').valueType(FeatureValueType.BOOLEAN).parentApplication(app).build()
    db.save(pastry)
    tofu = new DbApplicationFeature.Builder().key('tofu').name('tofu').valueType(FeatureValueType.BOOLEAN).parentApplication(app).build()
    db.save(tofu)
    db.save(new DbFeatureValue(person, false, pastry, env, 'true'))
    def retiredTofu = new DbFeatureValue(person, false, tofu, env, 'false')
    retiredTofu.retired = true
    db.save(retiredTofu)
  }

  void grant(String permissions) {
    db.save(new DbServiceAccountEnvironment.Builder().environment(env).serviceAccount(sa).permissions(permissions).build())
  }

  def "the key details carry the environment's info, with the management info over the user's"() {
    given:
      grant('READ')
    when:
      def details = api.getApiKeyDetails(env.id, serverKey, true)
    then:
      details.environmentInfo == ['pollInterval': '30', 'cacheControl': 'max-age=5', 'mgmt.cacheControl': 'no-store', 'chago': 'mgmt']
  }

  def "the key details carry the real application, portfolio and organisation"() {
    given:
      grant('READ')
    when:
      def details = api.getApiKeyDetails(env.id, clientKey, true)
    then:
      details.applicationId == app.id
      details.portfolioId == portfolio.id
      details.organizationId == org.id
      details.serviceKeyId == sa.id
  }

  def "retired values are left out only when asked (excludeRetired #excludeRetired)"() {
    given:
      grant('READ')
    when:
      def details = api.getApiKeyDetails(env.id, serverKey, excludeRetired)
    then:
      details.features*.feature*.key.sort() == keys
      details.features.find { it.feature.key == 'tofu' }?.value?.retired == tofuRetired
    where:
      excludeRetired | keys                      | tofuRetired
      true           | ['kwong_pastry']          | null
      false          | ['kwong_pastry', 'tofu']  | true
      null           | ['kwong_pastry', 'tofu']  | true
  }

  def "permissions carry the environment's info and parse roles with spaces and unknown ones"() {
    given:
      grant('READ, CHANGE_VALUE,,FWEND,LOCK ')
    when:
      def perms = api.getApiKeyPermissions(env.id, serverKey, 'kwong_pastry')
    then:
      perms.roles.toSet() == [RoleType.READ, RoleType.CHANGE_VALUE, RoleType.LOCK].toSet()
      perms.environmentInfo['pollInterval'] == '30'
      perms.environmentInfo['mgmt.cacheControl'] == 'no-store'
      perms.applicationId == app.id
      perms.portfolioId == portfolio.id
      perms.organizationId == org.id
  }

  def "an unknown key has no details and no permissions"() {
    given:
      grant('READ')
    expect:
      api.getApiKeyDetails(env.id, 'abu-chicken-kwong', true) == null
      api.getApiKeyPermissions(env.id, 'abu-chicken-kwong', 'kwong_pastry') == null
  }
}
