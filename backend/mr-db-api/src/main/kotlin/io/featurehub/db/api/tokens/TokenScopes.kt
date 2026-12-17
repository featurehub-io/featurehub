package io.featurehub.db.api.tokens

import io.featurehub.mr.model.PersonalAccessTokenScope

/**
 * A token's scopes as they are stored: lower-case names separated by spaces, as OAuth writes them (`read`, `full`).
 * The column is plain text with no constraint on the values, so a new scope needs no database migration.
 */
object TokenScopes {
  const val READ = "read"
  const val FULL = "full"

  /** the scopes this version knows. Anything else in a stored value is ignored, so a token can never gain by it */
  val known: Set<String> = setOf(READ, FULL)

  /** the stored form of a token with this scope */
  fun format(scope: PersonalAccessTokenScope): String = when (scope) {
    PersonalAccessTokenScope.READ -> READ
    PersonalAccessTokenScope.FULL -> FULL
  }

  // names are separated by any run of whitespace, as in OAuth's scope parameter
  private val whitespace = Regex("\\s+")

  /** the known scopes in a stored value. Every token may read, so `read` is always there */
  fun parse(stored: String?): Set<String> =
    (stored ?: "").split(whitespace).map { it.lowercase() }.filter { it in known }.toSet() + READ

  /**
   * The scope a stored value gives the token, as the API describes it today: full only when it says so. A value
   * written by a later version with scopes this one doesn't know is read, not full.
   */
  fun toApi(stored: String?): PersonalAccessTokenScope =
    if (FULL in parse(stored)) PersonalAccessTokenScope.FULL else PersonalAccessTokenScope.READ
}
