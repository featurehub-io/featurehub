package io.featurehub.db

import java.util.*

/**
 * A value: two filters on the same id and type are equal, so Opts holding them compare equal.
 */
data class FilterOpt(val id: UUID, val filter: FilterOptType)
