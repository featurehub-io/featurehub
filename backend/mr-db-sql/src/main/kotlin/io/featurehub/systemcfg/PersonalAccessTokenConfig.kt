package io.featurehub.systemcfg

import com.fasterxml.jackson.core.type.TypeReference
import io.featurehub.db.api.tokens.TokenScopes
import io.featurehub.jersey.config.CacheJsonMapper

import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.services.SystemConfigChange
import jakarta.inject.Inject
import org.glassfish.hk2.api.IterableProvider
import io.featurehub.mr.model.UpdatedSystemConfig
import java.util.*

/**
 * The organisation's switch for personal access tokens. Turning it off doesn't delete any token: every token is
 * refused while it is off, and works again (until it expires) if it is turned back on.
 */
class PersonalAccessTokenConfig @Inject constructor(
  // none where personal access tokens aren't served
  private val tokenApis: IterableProvider<PersonalAccessTokenApi>
) : KnownSystemConfigSource {
  /** the switch is read as JSON on every token request, so only true or false is stored */
  override fun presaveUpdateCheck(changes: List<UpdatedSystemConfig>, orgId: UUID): String? {
    changes.find { it.key == cfg_enabled }?.value?.let { value ->
      if (value !is Boolean) return "$cfg_enabled must be true or false"
    }

    changes.find { it.key == cfg_allowed_scopes }?.let { change ->
      val value = change.value ?: return null // cleared: every scope is allowed again
      if (value !is List<*> || value.any { it !is String }) {
        return "$cfg_allowed_scopes must be a list of scope names"
      }
      val unknown = TokenScopes.unknownRequested(value.map { it as String })
      if (unknown.isNotEmpty()) {
        return "$cfg_allowed_scopes has unknown scopes: ${unknown.sorted().joinToString(", ")}"
      }
    }

    return null
  }

  /** every token request reads the switch from a short cache, so a change applies straight away on this server */
  override fun configUpdateCheck(changes: Map<String, SystemConfigChange>, orgId: UUID) {
    if (changes.containsKey(cfg_enabled) || changes.containsKey(cfg_allowed_scopes)) {
      tokenApis.forEach { it.forgetEnabled() }
    }
  }

  companion object {
    const val cfg_enabled = "security.personal-access-tokens.enabled"
    const val cfg_allowed_scopes = "security.personal-access-tokens.allowed-scopes"

    private val stringListRef = object : TypeReference<List<String>>() {}

    private val log = org.slf4j.LoggerFactory.getLogger(PersonalAccessTokenConfig::class.java)

    /**
     * The scopes the stored (JSON list) value allows. Unset allows every scope, so nothing changes until an
     * organisation chooses; read is always allowed. A value that can't be read allows read only: it is a limit an
     * organisation set, so it fails closed rather than lifting it.
     */
    @JvmStatic
    fun storedAllowedScopes(stored: String?): Set<String> {
      if (stored.isNullOrBlank()) return TokenScopes.known
      return try {
        TokenScopes.allowedFromSetting(CacheJsonMapper.mapper.readValue(stored, stringListRef))
      } catch (e: Exception) {
        log.warn("personal access tokens: the stored {} can't be read, so tokens are limited to read until it is " +
          "saved again: {}", cfg_allowed_scopes, e.message)
        setOf(TokenScopes.READ)
      }
    }

    /**
     * Whether the stored (JSON) value turns tokens on. Only a stored `false` turns them off, and a quoted "false"
     * saved before the check above counts as off too, as it reads as off everywhere else. Unset means on.
     */
    @JvmStatic
    fun storedValueIsOn(stored: String?): Boolean {
      val value = stored?.trim()?.removeSurrounding("\"")?.trim()?.lowercase() ?: return true
      return value != "false"
    }

    val config = listOf(
      ValidSystemConfig(
        cfg_enabled,
        "Allow people to create personal access tokens, and accept them. Turning this off stops every CLI, script " +
          "and locally run MCP server that uses one.",
        false,
        KnownSystemConfigSource.boolRef,
        true, true
      ),
      ValidSystemConfig(
        cfg_allowed_scopes,
        "The scopes people's personal access tokens may hold: " + TokenScopes.known.joinToString(", ") + ". read is " +
          "always allowed. A token holding a scope that is taken away stops working until it is allowed again. full " +
          "covers every other scope, so while full is allowed a full token can still do what a scope left out " +
          "allows: take full away too to stop that.",
        false,
        stringListRef,
        false, TokenScopes.known.toList()
      )
    )
  }

  override val name: String
    get() = "personal-access-tokens"
  override val knownConfig: List<ValidSystemConfig>
    get() = config
  override val readOnlyConfg: List<ReadOnlySystemConfig>
    get() = listOf()
}
