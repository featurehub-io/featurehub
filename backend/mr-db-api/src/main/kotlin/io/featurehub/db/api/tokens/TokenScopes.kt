package io.featurehub.db.api.tokens

/**
 * A personal access token's scopes. A token holds a set of them, stored as lower-case names separated by spaces, as
 * OAuth writes them (`read features feature-values`). The column is plain text with no constraint on the values, so a
 * new scope needs no database migration.
 *
 * A scope only ever narrows what a token may do: the owner's own permissions are always checked too.
 */
object TokenScopes {
  const val READ = "read"
  const val FEATURE_VALUES = "feature-values"
  const val FEATURES = "features"
  const val GROUP_MANAGEMENT = "group-management"
  const val GROUP_MEMBERS = "group-members"
  const val PORTFOLIOS_APPLICATIONS = "portfolios-applications"
  const val FULL = "full"

  /** every scope this version knows, in the order they are offered, each with what it allows */
  val descriptions: Map<String, String> = linkedMapOf(
    READ to "Every read the owner may make. Every token has it.",
    FEATURE_VALUES to "Changing feature values in environments: locking, setting values, retiring and per-environment " +
      "strategies.",
    FEATURES to "Creating, changing and deleting features, feature groups and feature filters, and application and " +
      "portfolio rollout strategies.",
    GROUP_MANAGEMENT to "Creating, changing and deleting groups, and their permissions.",
    GROUP_MEMBERS to "Adding people to groups and removing them.",
    PORTFOLIOS_APPLICATIONS to "Creating, changing and deleting portfolios, applications and environments.",
    FULL to "Everything the owner may do, including people, SDK service accounts and system config. Covers any scope " +
      "added later.",
  )

  /** the scopes this version knows. Anything else in a stored value is ignored, so a token can never gain by it */
  val known: Set<String> = descriptions.keys

  // requested names, trimmed and lower-cased, leaving out blank and null entries (a client sending `["read", ""]` or
  // a null in the list means nothing by them)
  private fun names(requested: Collection<String?>): Set<String> =
    requested.mapNotNull { it?.trim()?.lowercase()?.takeIf { name -> name.isNotEmpty() } }.toSet()

  /** the stored form of a set of scopes, in the order they are offered, always with `read` */
  fun format(scopes: Collection<String?>): String {
    val held = names(scopes) + READ
    return known.filter { it in held }.joinToString(" ")
  }

  // names are separated by any run of whitespace, as in OAuth's scope parameter
  private val whitespace = Regex("\\s+")

  /** the known scopes in a stored value. Every token may read, so `read` is always there */
  fun parse(stored: String?): Set<String> =
    (stored ?: "").split(whitespace).map { it.lowercase() }.filter { it in known }.toSet() + READ

  /** the scopes in a stored value that aren't known here (written by a later version), which are ignored */
  fun unknown(stored: String?): Set<String> =
    (stored ?: "").split(whitespace).map { it.lowercase() }.filter { it.isNotEmpty() && it !in known }.toSet()

  /** the requested names that aren't scopes this version knows */
  fun unknownRequested(requested: Collection<String?>): Set<String> = names(requested).filter { it !in known }.toSet()

  /** the scopes, in offered order, as the API returns them */
  fun ordered(scopes: Set<String>): List<String> = known.filter { it in scopes }

  /**
   * The value of the organisation's allowed scopes setting as a set, or every scope when it isn't set. `read` is
   * always allowed: an organisation that wants no tokens turns them off instead.
   */
  fun allowedFromSetting(names: Collection<String?>?): Set<String> =
    if (names == null) known else (names(names).filter { it in known }.toSet() + READ)

  /** the scopes a token holds that the organisation doesn't allow, which suspend it */
  fun disallowed(held: Set<String>, allowed: Set<String>): Set<String> = held - allowed
}
