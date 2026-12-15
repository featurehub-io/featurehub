package io.featurehub.systemcfg

import io.featurehub.db.services.SystemConfigChange
import io.featurehub.mr.model.UpdatedSystemConfig
import java.util.*

/**
 * The organisation's switch for personal access tokens. Turning it off doesn't delete any token: every token is
 * refused while it is off, and works again (until it expires) if it is turned back on.
 */
class PersonalAccessTokenConfig : KnownSystemConfigSource {
  override fun presaveUpdateCheck(changes: List<UpdatedSystemConfig>, orgId: UUID): String? = null

  override fun configUpdateCheck(changes: Map<String, SystemConfigChange>, orgId: UUID) {
  }

  companion object {
    const val cfg_enabled = "security.personal-access-tokens.enabled"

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
