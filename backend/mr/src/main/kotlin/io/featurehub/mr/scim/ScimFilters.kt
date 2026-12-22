package io.featurehub.mr.scim

import com.unboundid.scim2.common.exceptions.BadRequestException
import com.unboundid.scim2.common.filters.Filter
import com.unboundid.scim2.common.filters.FilterType
import io.featurehub.db.api.ScimAttribute
import io.featurehub.db.api.ScimQuery

/**
 * The SCIM filters FeatureHub answers: `eq` on userName, externalId or displayName, joined with `and` and `or`. That
 * is what identity providers send to find a person before creating them. Anything else (other operators, other
 * attributes, `not`, deep nesting, long filters) is refused with 400 invalidFilter rather than answered wrongly, and
 * without reaching the database.
 */
object ScimFilters {
  const val USER_SCHEMA = "urn:ietf:params:scim:schemas:core:2.0:User"
  const val MAX_DEPTH = 4
  const val MAX_COMPARISONS = 20
  const val MAX_LENGTH = 2000

  private val attributes = mapOf(
    "username" to ScimAttribute.USER_NAME,
    "externalid" to ScimAttribute.EXTERNAL_ID,
    "displayname" to ScimAttribute.DISPLAY_NAME,
  )

  /** the query for a filter, null for none, or a [BadRequestException] saying why it can't be answered */
  @JvmStatic
  fun parse(filter: String?): ScimQuery? {
    if (filter.isNullOrBlank()) return null
    if (filter.length > MAX_LENGTH) {
      throw BadRequestException.invalidFilter("the filter may be at most $MAX_LENGTH characters")
    }
    val comparisons = intArrayOf(0)
    return convert(Filter.fromString(filter), 1, comparisons)
  }

  private fun convert(filter: Filter, depth: Int, comparisons: IntArray): ScimQuery {
    if (depth > MAX_DEPTH) {
      throw BadRequestException.invalidFilter("filters may nest at most $MAX_DEPTH deep")
    }

    return when (filter.filterType) {
      FilterType.AND -> ScimQuery.And(filter.combinedFilters.map { convert(it, depth + 1, comparisons) })
      FilterType.OR -> ScimQuery.Or(filter.combinedFilters.map { convert(it, depth + 1, comparisons) })
      FilterType.EQUAL -> {
        comparisons[0]++
        if (comparisons[0] > MAX_COMPARISONS) {
          throw BadRequestException.invalidFilter("a filter may have at most $MAX_COMPARISONS comparisons")
        }
        val path = filter.attributePath
        val schema = path.schemaUrn
        if (path.size() != 1 || path.getElement(0).valueFilter != null ||
          (schema != null && !schema.equals(USER_SCHEMA, ignoreCase = true))) {
          throw BadRequestException.invalidFilter("only userName, externalId and displayName can be filtered on")
        }
        val attribute = attributes[path.getElement(0).attribute.lowercase()]
          ?: throw BadRequestException.invalidFilter("only userName, externalId and displayName can be filtered on")
        val value = filter.comparisonValue
        if (value == null || !value.isTextual) {
          throw BadRequestException.invalidFilter("the value to compare with must be a string")
        }
        ScimQuery.Eq(attribute, value.textValue())
      }
      else -> throw BadRequestException.invalidFilter(
        "only eq, and, and or are supported, on userName, externalId and displayName")
    }
  }
}
