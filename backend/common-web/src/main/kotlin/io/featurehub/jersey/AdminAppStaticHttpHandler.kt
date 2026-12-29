package io.featurehub.jersey

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.utils.FallbackPropertyConfig
import org.glassfish.grizzly.WriteHandler
import org.glassfish.grizzly.http.Method
import org.glassfish.grizzly.http.io.NIOOutputStream
import org.glassfish.grizzly.http.server.Request
import org.glassfish.grizzly.http.server.Response
import org.glassfish.grizzly.http.server.StaticHttpHandler
import org.glassfish.grizzly.http.util.Header
import org.glassfish.grizzly.http.util.HttpStatus
import org.glassfish.grizzly.http.util.MimeType
import org.glassfish.grizzly.memory.Buffers
import org.glassfish.grizzly.memory.MemoryManager
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException

class AdminAppStaticHttpHandler constructor(private val offsetBaseUrl: String) :
  StaticHttpHandler(setOf(webAssetLocation(FallbackPropertyConfig.getConfig("web.asset.location", DEFAULT_LOCATION)))) {
  private val log: Logger = LoggerFactory.getLogger(AdminAppStaticHttpHandler::class.java)
  private val indexResource: File
  private val html: String
  @ConfigKey("cache-control.web.index")
  var indexCacheControlHeader: String? = "no-store, max-age=0"
  // the Admin UI's files keep their names from one build to the next, so the browser has to ask whether its copy is
  // still current; the Last-Modified and ETag sent with each file make that a 304 when it is
  @ConfigKey("cache-control.web.other")
  var restCacheControlHeader: String? = "no-cache"

  init {
    MimeType.add("wasm", "application/wasm")
    // the WebAssembly build's JavaScript support module: browsers refuse a module served as anything but JavaScript
    MimeType.add("mjs", "text/javascript")
    // Grizzly doesn't know these, and would send them as text/plain
    MimeType.add("json", "application/json")
    MimeType.add("ttf", "font/ttf")
    MimeType.add("otf", "font/otf")
    MimeType.add("woff2", "font/woff2")

    DeclaredConfigResolver.resolve(this)

    indexResource = preloadIndexHtml()
    html = loadIndexHtml(indexResource)

    log.trace("New html file is {}", html)
  }

  private fun loadIndexHtml(resource: File): String {
    val url = if (offsetBaseUrl.endsWith("/")) offsetBaseUrl.substring(0, offsetBaseUrl.length-1) else offsetBaseUrl
    return resource.readText(Charsets.UTF_8).replace("<base href=\"/\">",
      "<base href=\"${url}/\">")
  }

  private fun preloadIndexHtml(): File {
    val fileFolders = docRoots.array as Array<File>
    val uri = "index.html"
    var resource: File? = null
    var found = false

    for (webDir in fileFolders) {
      resource = File(webDir, uri)
      found = resource.exists()
    }

    if (!found) {
      throw RuntimeException("Unable to find index.html")
    }


    return resource!!
  }

  internal class NonBlockingBufferHandler(
    response: Response,
    outputStream: NIOOutputStream,
    private val text: String
  ) : WriteHandler {
    // keep the remaining size
    private val response: Response
    private val outputStream: NIOOutputStream
    private val mm: MemoryManager<*>

    init {
      this.response = response
      this.outputStream = outputStream
      mm = response.request.context.memoryManager
    }

    @Throws(Exception::class)
    override fun onWritePossible() {
      sendChunk()
    }

    override fun onError(t: Throwable) {
      response.setStatus(500, t.message)
      complete(true)
    }

    /**
     * Send the entire index html file.
     */
    @Throws(IOException::class)
    private fun sendChunk() {
      val buffer = Buffers.wrap(mm, text, Charsets.UTF_8)
      // mark it available for disposal after content is written
      buffer.allowBufferDispose(true)

      // write the Buffer
      outputStream.write(buffer)

      complete(false)
    }

    /**
     * Complete the download
     */
    private fun complete(isError: Boolean) {
      try {
        outputStream.close()
      } catch (e: IOException) {
        if (!isError) {
          response.setStatus(500, e.message)
        }
      }

      if (response.isSuspended) {
        response.resume()
      } else {
        response.finish()
      }
    }
  }

  companion object {
    private const val DEFAULT_LOCATION = "/var/www/html"

    /** Where every image had the version of the Admin UI for networks without internet access, before 1.12.0 */
    private const val OLD_INTRANET_LOCATION = "/var/www/html/intranet"

    /**
     * That version is now in images of its own, in the normal place. An install still set to the old folder would not
     * start, even with one of those images, so it gets the version its image does have.
     */
    internal fun webAssetLocation(
      configured: String, exists: (String) -> Boolean = { File(it, "index.html").exists() }
    ): String {
      if (configured.trimEnd('/') != OLD_INTRANET_LOCATION || exists(configured)) return configured

      LoggerFactory.getLogger(AdminAppStaticHttpHandler::class.java).warn(
        "web.asset.location is {}, which is no longer in this image: serving the Admin UI from {}. Remove the setting. " +
          "If people use FeatureHub without internet access, use the image whose name ends in -internal.",
        configured, DEFAULT_LOCATION)
      return DEFAULT_LOCATION
    }
  }

  @Throws(IOException::class)
  fun sendFile(response: Response) {
    response.setStatus(HttpStatus.OK_200)

    // In case this sendFile(...) is called directly by user - pickup the content-type
    pickupContentType(response, "index.html")
//    val length = html.length
//    response.contentLengthLong = length.toLong()
    response.addDateHeader(Header.Date, System.currentTimeMillis())

    response.suspend()

    val outputStream = response.nioOutputStream

    outputStream.notifyCanWrite(NonBlockingBufferHandler(response, outputStream, html))
  }

  /**
   * True only if the canonical (symlink and ".." resolved) location of [file] is the root folder or beneath it.
   * The trailing separator stops a sibling such as "/var/www/html-private" matching "/var/www/html".
   */
  private fun isWithin(root: File, file: File): Boolean {
    return try {
      val rootPath = root.canonicalPath
      val filePath = file.canonicalPath
      filePath == rootPath || filePath.startsWith(if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator)
    } catch (e: IOException) {
      false
    }
  }

  /**
   * Sends Last-Modified and an ETag for [resource] and, when the browser's copy is still the current one, answers 304
   * with no body. The ETag is weak as it names the file, whichever compressed copy of it is sent.
   */
  private fun notModified(request: Request, response: Response, resource: File): Boolean {
    // HTTP dates are to the second
    val lastModified = resource.lastModified() / 1000 * 1000
    val etag = "W/\"${resource.length()}-${lastModified}\""
    response.setHeader(Header.ETag, etag)
    response.addDateHeader(Header.LastModified, lastModified)

    val ifNoneMatch = request.getHeader(Header.IfNoneMatch)
    val current = if (ifNoneMatch != null) {
      ifNoneMatch.split(',').map { it.trim() }.any { it == "*" || it.removePrefix("W/") == etag.removePrefix("W/") }
    } else {
      val since = try { request.getDateHeader(Header.IfModifiedSince) } catch (e: IllegalArgumentException) { -1L }
      since >= 0 && lastModified <= since
    }

    if (current) {
      response.setStatus(HttpStatus.NOT_MODIFIED_304)
    }

    return current
  }

  // ------------------------------------------------------- Protected Methods
  @Throws(java.lang.Exception::class)
  fun internal_handle(uri: String, request: Request, response: Response): Boolean {
    var found = false
    val fileFolders = docRoots.array ?: return false
    var resource: File? = null
    var root: File? = null
    for (i in fileFolders.indices) {
      val webDir = fileFolders[i]
      root = webDir
      // local file
      resource = File(webDir, uri)

      // defence in depth: do not rely on the container having rejected ".." - anything that resolves
      // (including through symlinks) outside the mounted folder is treated as not found
      if (!isWithin(webDir, resource)) {
        log.warn("Refusing to serve path outside the web asset folder: {}", uri)
        found = false
        continue
      }

      val exists = resource.exists()
      val isDirectory = resource.isDirectory
      if (exists && isDirectory) {
        if (!isDirectorySlashOff && !uri.endsWith("/")) { // redirect to the same url, but with trailing slash
          response.setStatus(HttpStatus.MOVED_PERMANENTLY_301)
          response.setHeader(Header.Location, response.encodeRedirectURL("$uri/"))
          return true
        }
        val f = File(resource, "/index.html")
        if (f.exists() && isWithin(webDir, f)) {
          resource = f
          found = true
          break
        }
      }
      if (isDirectory || !exists) {
        found = false
      } else {
        found = true
        break
      }
    }
    if (!found) {
      if (log.isTraceEnabled) {
        log.trace("File not found {0}", resource)
      }
      return false
    }
    assert(resource != null)

    // If it's not HTTP GET - return method is not supported status
    if (Method.GET != request.method) {
      if (log.isTraceEnabled) {
        log.trace("File found {0}, but HTTP method {1} is not allowed", resource, request.method)
      }
      response.setStatus(HttpStatus.METHOD_NOT_ALLOWED_405)
      response.setHeader(Header.Allow, "GET")
      return true
    }

    response.setHeader("Cache-Control", restCacheControlHeader)
    // content type must come from the original file name, sendFile won't override it once set
    pickupContentType(response, resource!!.path)

    val hasVariants = PrecompressedAssets.hasVariants(resource)
    if (hasVariants) {
      response.addHeader(Header.Vary, "Accept-Encoding")
    }

    if (notModified(request, response, resource)) {
      return true
    }

    if (hasVariants) {
      val variant = if (response.response.isContentTypeSet)
        PrecompressedAssets.select(resource, request.getHeader(Header.AcceptEncoding))
          // the copy is another file, so it is checked for leading outside the folder as the original was
          ?.takeIf { isWithin(root!!, it.file) } else null

      if (variant != null) {
        response.setHeader(Header.ContentEncoding, variant.encoding)
        sendFile(response, variant.file)
        return true
      }
    }

    addToFileCache(request, response, resource)
    sendFile(response, resource)
    return true
  }


  public override fun handle(uri: String?, request: Request, response: Response?): Boolean {
    if (response != null && (uri == "/index.html" || uri == "index.html" || uri == null || uri == "/")) {
      response.setHeader("Cache-Control", indexCacheControlHeader)
      sendFile(response!!)
      return true
    }

    if (uri == null) {
      return false;
    }

    if (!internal_handle(uri, request, response!!)) {
      response.setHeader("Cache-Control", indexCacheControlHeader)
      sendFile(response!!)
    }

    return true
  }
}
