package io.featurehub.db.services

import io.ebean.typequery.PString

/**
 * Has at least one character in it. Oracle stores an empty string as null, and comparing anything to one is never true, so
 * `ne("")` finds nothing there.
 */
internal fun <R> PString<R>.hasText(): R = like("_%")
