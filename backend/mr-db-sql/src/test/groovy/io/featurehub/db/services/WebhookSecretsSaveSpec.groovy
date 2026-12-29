package io.featurehub.db.services

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.db.api.Opts
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.encryption.SymmetricEncrypter
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.encryption.WebhookEncryptionServiceImpl
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.CreateApplication
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.UpdateEnvironmentV2
import io.featurehub.mr.model.UpdatedSystemConfig
import io.featurehub.systemcfg.KnownSystemConfigSource
import io.featurehub.systemcfg.ReadOnlySystemConfig
import io.featurehub.systemcfg.ValidSystemConfig
import org.apache.commons.lang3.RandomStringUtils
import org.glassfish.hk2.api.IterableProvider

/**
 * Secrets in an environment's webhook settings and in header settings (e.g. Slack's) are encrypted when saved, and
 * the admin UI is sent a placeholder in their place. Every secret in the list is encrypted however the list is
 * written, and a placeholder sent back keeps the stored secret rather than replacing it.
 */
class WebhookSecretsSaveSpec extends Base2Spec {
  static final String ENCRYPTED = WebhookEncryptionService.ENCRYPTEDTEXT
  static final String HEADERS = "test.kwong.headers"

  // a reversible stand-in for real encryption
  static class ReversingEncrypter implements SymmetricEncrypter {
    String encrypt(String source, String salt) { "enc(${source})" }
    String decrypt(String encryptedSource, String salt) { encryptedSource.substring(4, encryptedSource.length() - 1) }
  }

  WebhookEncryptionService realEncryption
  EnvironmentSqlApi envApi
  Environment env

  def setup() {
    realEncryption = new WebhookEncryptionServiceImpl(new ReversingEncrypter())
    def cacheSource = Mock(CacheSource)
    envApi = new EnvironmentSqlApi(db, convertUtils, cacheSource, archiveStrategy,
      new InternalFeatureSqlApi(convertUtils, cacheSource, Mock(FeatureMessagingPublisher)), realEncryption)
    def appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, Mock(InternalFeatureApi))
    def portfolio = new DbPortfolio.Builder().name("ormkorn-" + RandomStringUtils.randomAlphabetic(8))
      .whoCreated(dbSuperPerson).organization(Finder.findDbOrganization()).build()
    db.save(portfolio)
    def app = appApi.createApplication(portfolio.id,
      new CreateApplication().name("lingorm-" + RandomStringUtils.randomAlphabetic(6)).description("x"), superPerson)
    if (db.currentTransaction() != null && db.currentTransaction().active) {
      db.currentTransaction().commitAndContinue()
    }
    env = envApi.create(new CreateEnvironment().name("isaan").description("x"), app.id, superPerson)
  }

  Map<String, String> storedWebhookInfo() {
    return db.find(DbEnvironment, env.id).webhookEnvironmentInfo
  }

  void saveWebhookInfo(Map<String, String> info) {
    def current = db.find(DbEnvironment, env.id)
    envApi.update(current.parentApplication.id,
      new UpdateEnvironmentV2().id(env.id).version(current.version).webhookEnvironmentInfo(info), Opts.empty(), superPerson)
  }

  def "every webhook secret in the list is encrypted, and a placeholder sent back keeps it"() {
    given:
      def list = "webhook.features.endpoint, webhook.features.headers.authorisation"
    when: "the secrets are saved, listed with a space after the comma"
      saveWebhookInfo(["webhook.features.encrypt": list,
                       "webhook.features.endpoint": "https://kwong.example/hook",
                       "webhook.features.headers.authorisation": "Bearer orm"])
      def saved = storedWebhookInfo()
    then: "both are encrypted"
      saved["webhook.features.endpoint"] == ENCRYPTED
      saved["webhook.features.headers.authorisation"] == ENCRYPTED
      saved["webhook.features.headers.authorisation.encrypted"] == "enc(Bearer orm)"
    when: "the admin UI saves them back unchanged, as placeholders"
      saveWebhookInfo(["webhook.features.encrypt": list,
                       "webhook.features.endpoint": ENCRYPTED,
                       "webhook.features.headers.authorisation": ENCRYPTED])
    then: "the secrets are kept"
      realEncryption.decrypt(storedWebhookInfo())["webhook.features.headers.authorisation"] == "Bearer orm"
      realEncryption.decrypt(storedWebhookInfo())["webhook.features.endpoint"] == "https://kwong.example/hook"
  }

  def "deleting a header whose name contains .deleted leaves the one named like the rest of it"() {
    given:
      saveWebhookInfo(["webhook.features.headers.X.deleted.Token": "old", "webhook.features.headers.X.Token": "keep"])
    when:
      saveWebhookInfo(["webhook.features.headers.X.deleted.Token.deleted": "", "webhook.features.headers.X-New": "old",
                       "webhook.features.headers.X.Token": "keep"])
    then:
      storedWebhookInfo().findAll { it.key.startsWith("webhook.features.headers.") } ==
        ["webhook.features.headers.X.Token": "keep", "webhook.features.headers.X-New": "old"]
  }

  def "a webhook secret stored in plain text before this fix is kept, and encrypted, when the placeholder is saved back"() {
    given: "what used to be stored: only the first key in the list encrypted"
      def dbEnv = db.find(DbEnvironment, env.id)
      dbEnv.webhookEnvironmentInfo = realEncryption.encrypt(["webhook.features.encrypt": "webhook.features.endpoint",
        "webhook.features.endpoint": "https://kwong.example/hook"]) + [
        "webhook.features.encrypt": "webhook.features.endpoint, webhook.features.headers.authorisation",
        "webhook.features.headers.authorisation": "Bearer orm"]
      db.save(dbEnv)
      db.currentTransaction()?.commitAndContinue()
    when: "the admin UI saves both back as placeholders"
      saveWebhookInfo(["webhook.features.encrypt": "webhook.features.endpoint, webhook.features.headers.authorisation",
                       "webhook.features.endpoint": ENCRYPTED,
                       "webhook.features.headers.authorisation": ENCRYPTED])
      def saved = storedWebhookInfo()
    then:
      saved["webhook.features.headers.authorisation"] == ENCRYPTED
      saved["webhook.features.headers.authorisation.encrypted"] == "enc(Bearer orm)"
      realEncryption.decrypt(saved)["webhook.features.endpoint"] == "https://kwong.example/hook"
  }

  def "a header setting's secrets sent back as placeholders are kept"() {
    given: "a header setting that needs encrypting"
      def source = Stub(KnownSystemConfigSource) {
        getName() >> "test"
        getKnownConfig() >> [new ValidSystemConfig(HEADERS, "headers", true,
          KnownSystemConfigSource.@Companion.encryptableHeaderRef, true, null, false)]
        getReadOnlyConfg() >> ([] as List<ReadOnlySystemConfig>)
        presaveUpdateCheck(_, _) >> null
      }
      IterableProvider<KnownSystemConfigSource> provider = Mock()
      provider.iterator() >> { [source].iterator() }
      def api = new SystemConfigSqlApi(convertUtils, provider, realEncryption)
      db.find(DbSystemConfig).where().eq("id.key", HEADERS).delete()
      def list = "x-api-key, authorization"
      def save = { Map<String, String> value ->
        def current = api.findConfigs([HEADERS]).find { it.key == HEADERS }
        api.updateConfigs([new UpdatedSystemConfig().key(HEADERS).version(current?.version ?: 0).value(value)],
          superuser, false)
      }
      def raw = { ->
        new ObjectMapper().readValue(db.find(DbSystemConfig).where().eq("id.key", HEADERS).findOne().value,
          new TypeReference<Map<String, String>>() {})
      }
    when: "both headers are saved"
      save([(HEADERS + ".encrypt"): list, "x-api-key": "chago", "authorization": "Bearer fiona"])
    then:
      raw()["x-api-key.encrypted"] == "enc(chago)"
      raw()["authorization.encrypted"] == "enc(Bearer fiona)"
    when: "they are sent back as placeholders, with one other header changed"
      save([(HEADERS + ".encrypt"): list, "x-api-key": ENCRYPTED, "authorization": ENCRYPTED, "x-uni": "1"])
    then: "the secrets are kept"
      raw()["x-api-key.encrypted"] == "enc(chago)"
      raw()["authorization.encrypted"] == "enc(Bearer fiona)"
      raw()["x-uni"] == "1"
  }

  def "the after-migration job encrypts a webhook secret stored in plain text, and leaves those already encrypted"() {
    given: "what used to be stored: only the first key in the list encrypted"
      def oldList = "webhook.features.endpoint, webhook.features.headers.authorisation"
      def dbEnv = db.find(DbEnvironment, env.id)
      def firstEncrypted = realEncryption.encrypt(["webhook.features.encrypt": "webhook.features.endpoint",
        "webhook.features.endpoint": "https://kwong.example/hook"])
      dbEnv.webhookEnvironmentInfo = firstEncrypted + ["webhook.features.encrypt": oldList,
        "webhook.features.headers.authorisation": "Bearer orm"]
      db.save(dbEnv)
    when:
      envApi.encryptStoredWebhookSecrets()
      def saved = storedWebhookInfo()
    then: "the plaintext secret is encrypted"
      saved["webhook.features.headers.authorisation"] == ENCRYPTED
      saved["webhook.features.headers.authorisation.encrypted"] == "enc(Bearer orm)"
    and: "the one already encrypted is as it was"
      saved["webhook.features.endpoint.salt"] == firstEncrypted["webhook.features.endpoint.salt"]
      saved["webhook.features.endpoint.encrypted"] == "enc(https://kwong.example/hook)"
    and: "the list is stored without spaces"
      saved["webhook.features.encrypt"] == "webhook.features.endpoint,webhook.features.headers.authorisation"
    when: "it runs again"
      envApi.encryptStoredWebhookSecrets()
    then: "nothing changes"
      storedWebhookInfo() == saved
  }

  def "the admin UI is never shown a webhook secret still stored in plain text"() {
    given:
      def dbEnv = db.find(DbEnvironment, env.id)
      dbEnv.webhookEnvironmentInfo = ["webhook.features.encrypt": "webhook.features.endpoint, webhook.features.headers.authorisation",
        "webhook.features.headers.authorisation": "Bearer orm"]
      db.save(dbEnv)
    when:
      def shown = new ConvertUtils(realEncryption).toEnvironment(db.find(DbEnvironment, env.id),
        Opts.opts(io.featurehub.db.api.FillOpts.Details))
    then:
      shown.webhookEnvironmentInfo["webhook.features.headers.authorisation"] == ENCRYPTED
      !shown.webhookEnvironmentInfo.containsKey("webhook.features.endpoint")
  }

  def "the after-migration job encrypts a header secret stored in plain text, whether or not its section is enabled"() {
    given: "a header setting whose second secret was stored in plain text"
      def api = new SystemConfigSqlApi(convertUtils, Mock(IterableProvider) { iterator() >> { [].iterator() } }, realEncryption)
      db.find(DbSystemConfig).where().eq("id.key", HEADERS).delete()
      def cfg = new DbSystemConfig(HEADERS, convertUtils.organizationId(), dbSuperPerson)
      def old = realEncryption.encrypt([(HEADERS + ".encrypt"): "x-api-key", "x-api-key": "chago"]) +
        [(HEADERS + ".encrypt"): "x-api-key, authorization", "authorization": "Bearer fiona", "x-uni": "1"]
      cfg.value = new ObjectMapper().writeValueAsString(old)
      db.save(cfg)
      def other = new DbSystemConfig("test.kwong.string", convertUtils.organizationId(), dbSuperPerson)
      other.value = '"tofu"'
      db.save(other)
    when:
      api.encryptStoredSecrets()
      def raw = new ObjectMapper().readValue(db.find(DbSystemConfig).where().eq("id.key", HEADERS).findOne().value,
        new TypeReference<Map<String, String>>() {})
    then:
      raw["authorization"] == ENCRYPTED
      raw["authorization.encrypted"] == "enc(Bearer fiona)"
      raw["x-api-key.encrypted"] == "enc(chago)"
      raw["x-api-key.salt"] == old["x-api-key.salt"]
      raw["x-uni"] == "1"
    and: "a setting that isn't a map of headers is left alone"
      db.find(DbSystemConfig).where().eq("id.key", "test.kwong.string").findOne().value == '"tofu"'
  }
}
