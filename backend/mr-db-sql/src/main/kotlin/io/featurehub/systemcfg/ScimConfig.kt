package io.featurehub.systemcfg

import com.fasterxml.jackson.core.type.TypeReference
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.services.ScimSwitches
import io.featurehub.db.services.SystemConfigChange
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.model.UpdatedSystemConfig
import jakarta.inject.Inject
import org.glassfish.hk2.api.IterableProvider
import java.util.UUID

/**
 * SCIM's System Config settings. Turning SCIM off keeps its tokens: every SCIM call gets 404 while it is off, and the
 * identity provider works again, unchanged, when it is turned back on.
 */
class ScimConfig @Inject constructor(
  // none where SCIM isn't served
  private val scimApis: IterableProvider<ScimTokenApi>
) : KnownSystemConfigSource {
  override fun presaveUpdateCheck(changes: List<UpdatedSystemConfig>, orgId: UUID): String? {
    changes.find { it.key == cfg_enabled }?.value?.let { value ->
      if (value !is Boolean) return "$cfg_enabled must be true or false"
    }
    changes.find { it.key == cfg_allow_superuser_email }?.value?.let { value ->
      if (value !is Boolean) return "$cfg_allow_superuser_email must be true or false"
    }

    for (switch in listOf(cfg_allow_superuser, cfg_allow_portfolio_admin)) {
      val change = changes.find { it.key == switch } ?: continue
      if (change.value != null && change.value !is Boolean) return "$switch must be true or false"
      // turning it off is refused while mappings need it, so it never leaves a mapping the policy doesn't permit. The
      // organisation's lock is held until the change commits, so a mapping being made meanwhile is either counted
      // here or made after the switch is off, and refused
      if (change.value != true) {
        ScimSwitches.lock(orgId)
        val needing = ScimSwitches.mappingsNeeding(switch, orgId)
        if (needing > 0) {
          val what = if (switch == cfg_allow_superuser) "the superuser group" else "portfolio admin and group member manager groups"
          return "remove the $needing ${if (needing == 1) "mapping" else "mappings"} to $what first"
        }
      }
    }

    changes.find { it.key == cfg_seat_cap }?.let { change ->
      val value = change.value ?: return null // cleared: no cap
      if (value !is Number || value.toDouble() != value.toLong().toDouble() || value.toLong() < 1 ||
        value.toLong() > Int.MAX_VALUE) {
        return "$cfg_seat_cap must be a whole number of at least 1, or empty for no cap"
      }
    }

    return null
  }

  override fun configUpdateCheck(changes: Map<String, SystemConfigChange>, orgId: UUID) {
    if (changes.containsKey(cfg_enabled) || changes.containsKey(cfg_seat_cap) ||
      changes.containsKey(cfg_allow_superuser) || changes.containsKey(cfg_allow_portfolio_admin)) {
      scimApis.forEach { it.forgetSettings() }
    }
  }

  companion object {
    const val cfg_enabled = "scim.enabled"
    const val cfg_seat_cap = "scim.seat-cap"
    const val cfg_allow_superuser = "scim.mapping.allow-superuser"
    const val cfg_allow_portfolio_admin = "scim.mapping.allow-portfolio-admin"
    const val cfg_allow_superuser_email = "scim.allow-superuser-email-change"

    private val intRef = object : TypeReference<Int>() {}

    /** only a stored true turns SCIM on: it is off until a superuser turns it on */
    @JvmStatic
    fun storedEnabled(stored: String?): Boolean =
      stored?.trim()?.removeSurrounding("\"")?.trim()?.lowercase() == "true"

    /** the stored cap, or null for none (unset, or a value that can't be read, which is logged where it is read) */
    @JvmStatic
    fun storedSeatCap(stored: String?): Int? {
      if (stored.isNullOrBlank()) return null
      return try {
        CacheJsonMapper.mapper.readValue(stored, Long::class.java)?.takeIf { it >= 1 }?.coerceAtMost(Int.MAX_VALUE.toLong())
          ?.toInt()
      } catch (e: Exception) {
        null
      }
    }

    val config = listOf(
      ValidSystemConfig(
        cfg_enabled,
        "Allow an identity provider (such as Okta or Microsoft Entra ID) to manage people through SCIM. While off, " +
          "every SCIM call gets 404; the SCIM tokens are kept.",
        false, KnownSystemConfigSource.boolRef, true, false
      ),
      ValidSystemConfig(
        cfg_seat_cap,
        "The most active people and admin service accounts SCIM may bring the organisation to. SCIM can't add or " +
          "activate anyone past it; adding people in the admin app isn't limited by it. Empty for no cap.",
        false, intRef, false, null
      ),
      ValidSystemConfig(
        cfg_allow_superuser,
        "Allow a directory group from the identity provider to be mapped to the superuser group, so that the identity " +
          "provider decides who is a superuser. Off by default: anyone who can change group membership in the " +
          "identity provider could then make themselves a superuser.",
        false, KnownSystemConfigSource.boolRef, true, false
      ),
      ValidSystemConfig(
        cfg_allow_portfolio_admin,
        "Allow a directory group from the identity provider to be mapped to a portfolio's admin group, or to a group " +
          "that manages a portfolio's group members (which can put anyone in the admin group). Off by default.",
        false, KnownSystemConfigSource.boolRef, true, false
      ),
      ValidSystemConfig(
        cfg_allow_superuser_email,
        "Allow SCIM to change a superuser's email address. A superuser signs in with it, so anyone who can change it " +
          "in the identity provider could take over their account. While off, SCIM's change is refused, and a " +
          "superuser's address is changed in FeatureHub.",
        false, KnownSystemConfigSource.boolRef, true, false
      ),
    )
  }

  override val name: String
    get() = "scim"
  override val knownConfig: List<ValidSystemConfig>
    get() = config
  override val readOnlyConfg: List<ReadOnlySystemConfig>
    get() = listOf()
}
