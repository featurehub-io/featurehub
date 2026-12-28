package io.featurehub.systemcfg

import io.featurehub.db.services.SystemConfigChange
import io.featurehub.mr.model.UpdatedSystemConfig
import java.util.*

class SiteConfig : KnownSystemConfigSource {
  override fun presaveUpdateCheck(changes: List<UpdatedSystemConfig>, orgId: UUID): String? {
    return null
  }

  override fun configUpdateCheck(changes: Map<String, SystemConfigChange>, orgId: UUID) {
  }

  companion object {
    const val cfg_url = "site.url"

    val config = listOf(
      ValidSystemConfig(
        cfg_url,
        "The site's url",
        false,
        KnownSystemConfigSource.stringRef,
        true, "http://localhost:8085"
      )
    )
  }

  override val name: String
    get() = "site"
  override val knownConfig: List<ValidSystemConfig>
    get() = config
  override val readOnlyConfg: List<ReadOnlySystemConfig>
    get() = listOf()
}
