package io.featurehub.jersey

import java.io.File

/**
 * The admin frontend build (admin-frontend/build/build.sh) writes .br and .gz copies next to the
 * compressible static assets (main-<sha>.js, canvaskit wasm, etc). This picks the best one the
 * client will accept so it can be sent as-is with a Content-Encoding header, avoiding compressing
 * the same immutable file on every request.
 */
object PrecompressedAssets {
  data class Variant(val file: File, val encoding: String)

  // in the order we prefer them, when the client has no preference
  private val encodings = listOf("br" to ".br", "gzip" to ".gz")

  /**
   * true if any precompressed copy of this resource exists, in which case the response varies on Accept-Encoding
   * regardless of which representation we send.
   */
  fun hasVariants(resource: File): Boolean {
    return !isPrecompressedFile(resource) && encodings.any { (_, suffix) -> variantFile(resource, suffix) != null }
  }

  /**
   * The copy in the encoding the client gives the highest q value, or null if there is none it accepts. An accepted
   * copy is sent even when the client would rather have the file uncompressed (identity).
   */
  fun select(resource: File, acceptEncoding: String?): Variant? {
    if (acceptEncoding.isNullOrBlank() || isPrecompressedFile(resource)) {
      return null
    }

    // the sort is stable, so encodings the client likes equally stay in our order
    return encodings
      .map { (encoding, suffix) -> Triple(encoding, suffix, quality(acceptEncoding, encoding)) }
      .filter { (_, _, quality) -> quality > 0 }
      .sortedByDescending { (_, _, quality) -> quality }
      .firstNotNullOfOrNull { (encoding, suffix, _) -> variantFile(resource, suffix)?.let { Variant(it, encoding) } }
  }

  /**
   * The compressed copy, unless it is older than the file it was made from: someone who edits a file in assets they
   * mount themselves, without compressing it again, must not have the old content served. Compared in whole seconds, as
   * not everything that copies the modified time (compressors, image layers) keeps more than that.
   */
  private fun variantFile(resource: File, suffix: String): File? {
    return File(resource.path + suffix)
      .takeIf { it.isFile && it.lastModified() / 1000 >= resource.lastModified() / 1000 }
  }

  private fun isPrecompressedFile(resource: File): Boolean {
    return encodings.any { (_, suffix) -> resource.name.endsWith(suffix) }
  }

  fun acceptsEncoding(acceptEncoding: String?, encoding: String): Boolean = quality(acceptEncoding, encoding) > 0

  /**
   * The q value of an encoding, 0 meaning "not acceptable". RFC 9110 Accept-Encoding: an explicitly listed coding wins,
   * otherwise "*" applies, otherwise not acceptable. x-gzip is treated as an alias of gzip.
   */
  private fun quality(acceptEncoding: String?, encoding: String): Double {
    if (acceptEncoding.isNullOrBlank()) {
      return 0.0
    }

    var wildcard: Double? = null

    for (part in acceptEncoding.split(',')) {
      val pieces = part.split(';')
      var name = pieces[0].trim().lowercase()
      if (name == "x-gzip") {
        name = "gzip"
      }

      if (name.isEmpty()) {
        continue
      }

      val q = pieces.drop(1)
        .map { it.trim() }
        .firstOrNull { it.startsWith("q=", ignoreCase = true) }
        ?.substring(2)?.trim()?.toDoubleOrNull() ?: 1.0

      if (name == encoding) {
        return q
      }

      if (name == "*") {
        wildcard = q
      }
    }

    return wildcard ?: 0.0
  }
}
