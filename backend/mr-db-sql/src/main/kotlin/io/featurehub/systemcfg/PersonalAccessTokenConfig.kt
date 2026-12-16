package io.featurehub.systemcfg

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
    val value = changes.find { it.key == cfg_enabled }?.value ?: return null
    return if (value is Boolean) null else "$cfg_enabled must be true or false"
  }

  /** every token request reads the switch from a short cache, so a change applies straight away on this server */
  override fun configUpdateCheck(changes: Map<String, SystemConfigChange>, orgId: UUID) {
    if (changes.containsKey(cfg_enabled)) {
      tokenApis.forEach { it.forgetEnabled() }
    }
  }

  companion object {
    const val cfg_enabled = "security.personal-access-tokens.enabled"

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
