package io.featurehub.db.services

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.KotlinModule
import io.ebean.annotation.Transactional
import io.featurehub.db.api.SystemConfigApi
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbSystemConfig
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.model.SystemConfig
import io.featurehub.mr.model.UpdatedSystemConfig
import io.featurehub.systemcfg.KnownSystemConfigSource
import io.featurehub.systemcfg.ValidSystemConfig
import jakarta.inject.Inject
import org.glassfish.hk2.api.IterableProvider
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.*


/**
 * this one will decrypt if requested
 */
interface InternalSystemConfigApi {
  fun findConfig(key: String, orgId: UUID, configDefinitions: List<ValidSystemConfig>): DbSystemConfig?
  fun findConfigs(vararg keys: String, orgId: UUID, configDefinitions: List<ValidSystemConfig>): Map<String, SystemConfig>
  fun findConfigs(keys: Collection<String>, orgId: UUID, configDefinitions: List<ValidSystemConfig>): Map<String, SystemConfig>
  fun mapVal(config: DbSystemConfig, configDefinitions: List<ValidSystemConfig>): SystemConfig?

  // this allows us to remove some config, such as when we are wiping it at a system level (either we don't know the
  // person who is doing it or because its the system cleaning up)
  fun removeConfig(key: String, orgId: UUID)
}

class InternalSystemConfigSqlApi @Inject constructor(private val conversions: Conversions) : InternalSystemConfigApi {
  private val mapper = ObjectMapper().apply {
    registerModule(KotlinModule.Builder().build())
      .registerModule(JavaTimeModule())
  }

  override fun findConfig(key: String, orgId: UUID, configDefinitions: List<ValidSystemConfig>): DbSystemConfig? {
    return QDbSystemConfig().id.key.eq(key).id.orgId.eq(orgId).findOne()
  }

  override fun findConfigs(vararg keys: String, orgId: UUID, configDefinitions: List<ValidSystemConfig>): Map<String, SystemConfig> {
    return QDbSystemConfig().id.key.`in`(keys.toList()).id.orgId.eq(orgId).findList().mapNotNull { mapVal(it, configDefinitions) }
      .associateBy { it.key }
  }

  override fun findConfigs(keys: Collection<String>, orgId: UUID, configDefinitions: List<ValidSystemConfig>): Map<String, SystemConfig> {
    return QDbSystemConfig().id.key.`in`(keys).id.orgId.eq(orgId).findList().mapNotNull { mapVal(it, configDefinitions) }.associateBy { it.key }
  }

  override fun mapVal(config: DbSystemConfig, configDefinitions: List<ValidSystemConfig>): SystemConfig? {
    val sysCfg = configDefinitions.find { it.key == config.key }
    if (sysCfg == null) return null // may not exist any more

    return SystemConfig()
      .key(config.key)
      .encrypted(sysCfg.requiresEncryption)
      .value(mapVal(config.value, sysCfg.dataType))
  }

  override fun removeConfig(key: String, orgId: UUID) {
    QDbSystemConfig().id.key.eq(key).id.orgId.eq(orgId).delete()
  }

  private fun mapVal(config: String?, ref: TypeReference<*>): Any? {
    if (config == null) return null

    return mapper.readValue(config, ref)
  }

}

data class SystemConfigChange(var original: SystemConfig?, val updated: SystemConfig)

class SystemConfigSqlApi @Inject constructor(
  private val conversions: Conversions,
  private val configProvider: IterableProvider<KnownSystemConfigSource>,
  private val encryptionService: WebhookEncryptionService
) : SystemConfigApi {
  private val mapper = ObjectMapper().apply {
    registerModule(KotlinModule.Builder().build())
      .registerModule(JavaTimeModule())
  }

  private val systemConfigMap =
    configProvider.map { it.knownConfig }.flatten().associateBy { it.key }
  private val knownConfigs = configProvider.map { it.name.lowercase() }.toSet()

  init {
    log.info("system-config sections enabled: {}", knownConfigs)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(SystemConfigSqlApi::class.java)
  }

  override fun updateConfigs(configs: List<UpdatedSystemConfig>, whoUpdated: UUID?, allowInternal: Boolean): List<SystemConfig> {
    val updatedConfigs = checkAndSave(configs, whoUpdated, allowInternal)

    // after the save is committed, so a source that caches a value (such as the personal access token switch) can let
    // it go, and isn't read again from before the change
    if (updatedConfigs.isNotEmpty()) {
      configProvider.forEach { it.configUpdateCheck(updatedConfigs, conversions.organizationId()) }
    }

    return updatedConfigs.values.map { it.updated }
  }

  /**
   * The checks and the save in one transaction, so a lock a source's check takes (such as SCIM's, while a mapping
   * switch goes off) is held until the change is committed. A refused check throws before anything is written, so
   * there is nothing to roll back, and a surrounding transaction carries on.
   */
  @Transactional(noRollbackFor = [SystemConfigApi.UpdateSystemConfigFailedException::class])
  private fun checkAndSave(
    configs: List<UpdatedSystemConfig>, whoUpdated: UUID?, allowInternal: Boolean
  ): Map<String, SystemConfigChange> {
    // first, as a change with several values would otherwise lock whoever makes it (saving one that is already there) and
    // then the organisation (saving a new one): see ScimSwitches for the order
    ScimSwitches.lock(conversions.organizationId())

    // check for invalid entries
    configProvider.forEach { provider ->
      provider.presaveUpdateCheck(configs, conversions.organizationId())?.let { failure ->
        throw SystemConfigApi.UpdateSystemConfigFailedException(failure)
      }
    }

    // reject the whole update before anything is written if any value has been changed elsewhere
    checkVersions(configs, allowInternal)

    val updatedBy = conversions.byPerson(whoUpdated)
    val originalConfigs = findConfigs(configs.map { it.key })
    val updatedConfigs =
      configs.mapNotNull {
        val systemConfig = systemConfigMap[it.key]

        val updateResult = if (systemConfig == null || (systemConfig.internalOnly && !allowInternal) ) null else mapToStoredValue(it, systemConfig)
        if (updateResult == null || updateResult.skip) null else updateConfig(it, updatedBy, updateResult)
      }.map { Pair(it.key, SystemConfigChange(null, it)) }.toMap()

    originalConfigs.forEach { cfg ->
      updatedConfigs[cfg.key]?.let {
        it.original = cfg
      }
    }

    return updatedConfigs
  }

  /**
   * If a stored config's version doesn't match the one the caller last saw, someone else (another admin, or a
   * flow such as Slack's OAuth connect) has changed it since. Saving over it would silently do nothing, so
   * tell the caller to refresh instead.
   */
  private fun checkVersions(configs: List<UpdatedSystemConfig>, allowInternal: Boolean) {
    val updatable = configs.filter { cfg ->
      systemConfigMap[cfg.key]?.let { !it.internalOnly || allowInternal } ?: false
    }
    if (updatable.isEmpty()) return

    val stored = QDbSystemConfig().id.key.`in`(updatable.map { it.key }).id.orgId.eq(conversions.organizationId())
      .findList().associateBy { it.key }

    updatable.forEach { cfg ->
      stored[cfg.key]?.let { existing ->
        if (existing.version != cfg.version) {
          throw SystemConfigApi.UpdateSystemConfigFailedException(
            "Configuration `${cfg.key}` has been changed elsewhere, please refresh and try again")
        }
      }
    }
  }

  inner class UpdateResult(val value: String?, val skip: Boolean)

  fun updateConfig(config: UpdatedSystemConfig, updatedBy: DbPerson?, updateResult: UpdateResult): SystemConfig? {
    if (!systemConfigMap.containsKey(config.key)) {
      return null
    }

    val org = conversions.organizationId()
    val cfg = QDbSystemConfig().id.key.eq(config.key).id.orgId.eq(org).findOne()
    if (cfg == null) {
      // in  this case, it has never been seen before by the database (i.e. we never stored it), so
      // we now need to store it.

      val newCfg = DbSystemConfig(config.key, org, updatedBy).apply {

        updateResult.value?.let {
          value = it
        }

        save()
      }

      return mapVal(newCfg)
    }

    if (cfg.version != config.version) {
      return null
    }

    cfg.apply {
      value = updateResult.value
      whoUpdated = updatedBy
      save()
    }

    return mapVal(cfg)
  }

  fun mapToStoredValue(config: UpdatedSystemConfig, definition: ValidSystemConfig): UpdateResult {
    var updatedVal = config.value ?: return UpdateResult(null, false)

    if (definition.requiresEncryption && definition.dataType == KnownSystemConfigSource.stringRef &&
          updatedVal == WebhookEncryptionService.ENCRYPTEDTEXT) {
      return UpdateResult(null, true) // don't bother using this, it hasn't actually changed
    }

    // a blank secret is no secret: store it as cleared rather than encrypting an empty string, which would
    // otherwise still count as "set" (e.g. Slack would consider its token present)
    if (definition.requiresEncryption && definition.dataType == KnownSystemConfigSource.stringRef &&
          updatedVal.toString().isBlank()) {
      return UpdateResult(null, false)
    }

    if (definition.requiresEncryption) {
      if (definition.dataType == KnownSystemConfigSource.encryptableHeaderRef) {
        if (updatedVal is Map<*,*>) {
          // a secret sent back as the placeholder hasn't changed, so keep what is stored rather than the placeholder
          val value = encryptionService.keepUnchangedSecrets(storedHeaders(config.key),
            updatedVal as Map<String,String>).toMutableMap()

          // if any fields hold deleted values, delete them
          val deleteFields = value["${config.key}.deleted"]

          deleteFields?.let {
            it.split(",").forEach { deletedKey ->
              value.remove(deletedKey)
              value.remove("$deletedKey.deleted")
              value.remove("$deletedKey.salt")
              value.remove("$deletedKey.encrypted")
            }
            value.remove("${config.key}.deleted")
          }

          updatedVal = encryptionService.encrypt(value)
        }
      } else if (definition.dataType == KnownSystemConfigSource.stringRef) {
        updatedVal = encryptionService.encryptSingle(updatedVal.toString())!!
      }
    }

    return UpdateResult(mapper.writeValueAsString(updatedVal), false)
  }

  override fun findConfigs(filters: List<String>): List<SystemConfig> {
    if (filters.isEmpty()) {
      return systemConfigMap.values.filter { !it.internalOnly }.map { SystemConfig().key(it.key).version(-1).encrypted(it.requiresEncryption) }
    }

    val foundKeys = filters.map { filter ->
      QDbSystemConfig().id.key.startsWith(filter).id.orgId.eq(conversions.organizationId()).findList()
        // one that isn't known was saved for a setting that has been removed since, or is off now
        .filter { systemConfigMap[it.key]?.internalOnly == false }
        .map(this::mapVal)
    }.flatten().associateBy { it.key }

    // find all those keys that could/should have values but don't
    val valReturn = filters.map { filter ->
      systemConfigMap.values.filter { !it.internalOnly && it.createIfMissing && foundKeys[it.key] == null && it.key.startsWith(filter) }.map {
        SystemConfig().key(it.key).encrypted(it.requiresEncryption).value(it.defaultValue).version(-1)
      }
    }.flatten()

    // now yoink in any read only fields
    val readOnlys = filters.map { filter ->
      configProvider.map { it.readOnlyConfg }.flatten().filter { it.key.startsWith(filter) }.map { SystemConfig().value(it.defaultValue).version(-1).key(it.key).encrypted(false) }
    }.flatten()

    return foundKeys.values + valReturn + readOnlys
  }

  override fun isEnabled(configSection: String): Boolean {
    return knownConfigs.contains(configSection.lowercase())
  }

  override fun decryptSystemConfig(key: String, mapKey: String?): String? {
    val sysConfig = systemConfigMap[key] ?: throw SystemConfigApi.NoSuchKeyException()
    if (sysConfig.internalOnly) return null
    if (!sysConfig.requiresEncryption) return null
    val config = QDbSystemConfig().id.key.eq(key).id.orgId.eq(conversions.organizationId()).findOne() ?: return null
    if (config.value == null) return null
    val value = mapper.readValue(config.value, sysConfig.dataType)

    if (sysConfig.dataType == KnownSystemConfigSource.encryptableHeaderRef) {
      val indexKey = mapKey ?: return null
      val decrypted = encryptionService.decrypt(value as Map<String,String>)
      return decrypted[indexKey]
    } else if (sysConfig.dataType == KnownSystemConfigSource.stringRef) {
      return encryptionService.decryptSingle(value.toString())
    }

    return null
  }

  override fun encryptStoredSecrets() {
    var updated = 0
    // the settings that hold secret headers are those with an encrypt list. Look at every one, not only those whose
    // section is enabled now, as a section turned off still holds what was saved while it was on
    QDbSystemConfig().value.isNotNull.findList().forEach { cfg ->
      val stored = try {
        mapper.readValue(cfg.value, KnownSystemConfigSource.encryptableHeaderRef)
      } catch (e: Exception) {
        return@forEach // not a map of headers
      }

      if (encryptionService.getAllKeysEnabledForEncryption(stored).isEmpty()) return@forEach

      val encrypted = encryptionService.encrypt(stored)
      if (encrypted != stored) {
        cfg.value = mapper.writeValueAsString(encrypted)
        cfg.save()
        updated++
      }
    }
    log.info("Encrypted the stored secrets of {} system config setting(s)", updated)
  }

  private fun storedHeaders(key: String): Map<String, String>? {
    val json = QDbSystemConfig().id.key.eq(key).id.orgId.eq(conversions.organizationId()).findOne()?.value
      ?: return null

    return try {
      mapper.readValue(json, KnownSystemConfigSource.encryptableHeaderRef)
    } catch (e: Exception) {
      null
    }
  }

  /**
   * These are for public use, so once the key is encrypted, it won't decrypt
   */
  fun mapVal(config: DbSystemConfig): SystemConfig {
    val sysConfig = systemConfigMap[config.key]
    val encrypted = sysConfig?.requiresEncryption ?: false
    val value = if (config.value == null) null else (if (encrypted)
      mapEncryptedVal(config.value!!, sysConfig?.dataType ?: KnownSystemConfigSource.stringRef, config.key)
      else mapVal(config.value!!, sysConfig?.dataType ?: KnownSystemConfigSource.stringRef))
    return SystemConfig()
      .key(config.key)
      .encrypted(encrypted)
      .version(config.version)
      .value(value)
  }

  private fun mapEncryptedVal(json: String, ref: TypeReference<*>, key: String): Any? {
    if (ref == KnownSystemConfigSource.stringRef) {
      return WebhookEncryptionService.ENCRYPTEDTEXT
    } else if (ref == KnownSystemConfigSource.encryptableHeaderRef) {
      val map = mapper.readValue(json, KnownSystemConfigSource.encryptableHeaderRef)
      val data = encryptionService.filterAndReplaceWithPlaceholder(map)
      if (data["${key}.encrypt"] == null) {
        data["${key}.encrypt"] = "";
      }
      return data
    }

    return null
  }

  private fun mapVal(json: String, ref: TypeReference<*>): Any {
    return mapper.readValue(json, ref)
  }
}
