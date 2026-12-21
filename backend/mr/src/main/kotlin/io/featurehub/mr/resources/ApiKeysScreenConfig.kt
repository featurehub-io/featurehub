package io.featurehub.mr.resources

import io.featurehub.mr.model.Person
import java.util.UUID

/**
 * Settings the host gives the API Keys screen (ApiKeysResponse.config), for example whether it can show something the
 * open-source version doesn't have. The screen ignores settings it doesn't understand.
 *
 * A host binds its own to this interface. The default ([NoApiKeysScreenConfig]) is bound with a lower rank, so the host's
 * is used whichever of them is bound first, and needs no rank itself.
 */
interface ApiKeysScreenConfig {
  fun config(portfolioId: UUID, applicationId: UUID?, person: Person): Map<String, Any>
}

/** Open-source FeatureHub has no settings for the API Keys screen. */
class NoApiKeysScreenConfig : ApiKeysScreenConfig {
  override fun config(portfolioId: UUID, applicationId: UUID?, person: Person): Map<String, Any> = emptyMap()
}
