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
      new UpdateEnvironmentV2().id(env.id).version(current.version).webhookEnvironmentInfo(info), Opts.empty())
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
}
