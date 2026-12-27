package io.featurehub.jersey

import org.glassfish.grizzly.http.server.HttpServer
import org.glassfish.grizzly.http.server.NetworkListener
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class AdminAppStaticHttpHandlerSpec extends Specification {
  @TempDir
  File webDir

  HttpServer server
  int port
  String js = "console.log('lingling kwong, orm kornaphat, always wonder');\n" * 50

  def setup() {
    new File(webDir, "index.html").text = '<html><head><base href="/"></head></html>'
    new File(webDir, "main-ormkorn.js").text = js
    new File(webDir, "main-ormkorn.js.gz").withOutputStream { os ->
      new GZIPOutputStream(os).withCloseable { it.write(js.getBytes("UTF-8")) }
    }
    new File(webDir, "kwong-pastry.css").text = "body { color: pink; }"
    // the WebAssembly build's JavaScript support module and the module itself
    gzipped("main-chago.mjs", js.getBytes("UTF-8"))
    gzipped("main-chago.wasm", ([0, 97, 115, 109, 1, 0, 0, 0] * 200) as byte[])

    System.setProperty("web.asset.location", webDir.absolutePath)

    server = new HttpServer()
    def listener = new NetworkListener("test", "127.0.0.1", 0)
    server.addListener(listener)
    server.serverConfiguration.addHttpHandler(new DelegatingHandler(new AdminAppStaticHttpHandler("/")), "/")
    server.start()
    port = listener.port
  }

  void gzipped(String name, byte[] content) {
    new File(webDir, name).bytes = content
    new File(webDir, "${name}.gz").withOutputStream { os ->
      new GZIPOutputStream(os).withCloseable { it.write(content) }
    }
  }

  def cleanup() {
    server?.shutdownNow()
    System.clearProperty("web.asset.location")
  }

  HttpURLConnection get(String path, String acceptEncoding) {
    def conn = (HttpURLConnection) new URL("http://127.0.0.1:${port}${path}").openConnection()
    if (acceptEncoding != null) {
      conn.setRequestProperty("Accept-Encoding", acceptEncoding)
    }
    return conn
  }

  def "precompressed gzip asset is served with content-encoding and the original content type"() {
    when:
      def conn = get("/main-ormkorn.js", "gzip, deflate, br")
      def body = new GZIPInputStream(conn.inputStream).text
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == "gzip"
      conn.getHeaderField("Vary") == "Accept-Encoding"
      conn.contentType.startsWith("application/javascript") || conn.contentType.startsWith("text/javascript")
      conn.getHeaderField("Content-Length") as long == new File(webDir, "main-ormkorn.js.gz").length()
      body == js
  }

  def "the fonts for other languages are sent as fonts"() {
    given:
      new File(webDir, "notosansthai.woff2").bytes = [1, 2, 3] as byte[]
    expect:
      get("/notosansthai.woff2", null).contentType.startsWith("font/woff2")
  }

  def "identity is served when the client does not accept gzip"() {
    when:
      def conn = get("/main-ormkorn.js", "identity")
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == null
      conn.getHeaderField("Vary") == "Accept-Encoding"
      conn.inputStream.text == js
  }

  def "a compressed copy asked for by its own name is sent as the file it is"() {
    when:
      def conn = get("/main-ormkorn.js.gz", "gzip")
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == null
      conn.getHeaderField("Vary") == null
      conn.inputStream.bytes == new File(webDir, "main-ormkorn.js.gz").bytes
  }

  def "assets with no precompressed copy are served unchanged"() {
    when:
      def conn = get("/kwong-pastry.css", "gzip")
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == null
      conn.getHeaderField("Vary") == null
      conn.inputStream.text == "body { color: pink; }"
  }

  def "precompressed WebAssembly files keep the content types browsers require"() {
    when:
      def conn = get("/${name}", "gzip")
      def body = new GZIPInputStream(conn.inputStream).bytes
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == "gzip"
      // a module served as anything but JavaScript is refused, and instantiateStreaming needs application/wasm
      conn.contentType.startsWith(contentType)
      body == new File(webDir, name).bytes
    where:
      name              | contentType
      "main-chago.mjs"  | "text/javascript"
      "main-chago.wasm" | "application/wasm"
  }

  def "the brotli copy is sent to a client that accepts it"() {
    given:
      // the server sends the copy as it is, so it doesn't need to be real brotli
      def compressed = "brotli of ormkorn".getBytes("UTF-8")
      new File(webDir, "main-ormkorn.js.br").bytes = compressed
    when:
      def conn = get("/main-ormkorn.js", "gzip, deflate, br")
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == "br"
      conn.getHeaderField("Vary") == "Accept-Encoding"
      conn.getHeaderField("Content-Length") as int == compressed.length
      conn.contentType.contains("javascript")
      conn.inputStream.bytes == compressed
  }

  def "a file whose type isn't known has the same type compressed as it has uncompressed"() {
    given:
      gzipped("tofu.charsiu", js.getBytes("UTF-8"))
    when:
      def compressed = get("/tofu.charsiu", "gzip")
      def plain = get("/tofu.charsiu", "identity")
    then:
      compressed.getHeaderField("Content-Encoding") == "gzip"
      plain.getHeaderField("Content-Encoding") == null
      // not application/gzip, which is the type of the copy
      compressed.contentType == plain.contentType
      new GZIPInputStream(compressed.inputStream).text == js
  }

  def "the server knows the type of every kind of file the build compresses (#extension)"() {
    given:
      gzipped("fiona.${extension}", js.getBytes("UTF-8"))
    when:
      def conn = get("/fiona.${extension}", "gzip")
    then:
      conn.getHeaderField("Content-Encoding") == "gzip"
      // what a file of any type it doesn't know is given
      !conn.contentType.startsWith("text/plain")
    where:
      extension << ["js", "mjs", "wasm", "css", "json", "svg", "ttf", "otf"]
  }

  def "a compressed copy that leads outside the web folder is not served"() {
    given:
      def outside = Files.createTempFile("keep-silent", ".gz")
      outside.toFile().text = "TOP-SECRET-CHAGO"
      new File(webDir, "juad.js").text = js
      Files.createSymbolicLink(new File(webDir, "juad.js.gz").toPath(), outside)
      new File(webDir, "juad.js").lastModified = outside.toFile().lastModified()
    when:
      def conn = get("/juad.js", "gzip")
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == null
      conn.inputStream.text == js
    cleanup:
      Files.deleteIfExists(outside)
  }

  def "a file edited since it was compressed is sent as it is now"() {
    given:
      def file = new File(webDir, "main-ormkorn.js")
      file.text = "always wonder"
      file.lastModified = new File(webDir, "main-ormkorn.js.gz").lastModified() + 5000
    when:
      def conn = get("/main-ormkorn.js", "gzip")
    then:
      conn.responseCode == 200
      conn.getHeaderField("Content-Encoding") == null
      conn.inputStream.text == "always wonder"
  }

  def "the browser checks its copy of a file each time, as the files keep their names from one build to the next"() {
    when:
      def conn = get("/kwong-pastry.css", null)
    then:
      conn.responseCode == 200
      conn.getHeaderField("Cache-Control") == "no-cache"
      conn.getHeaderField("ETag") != null
      conn.getHeaderFieldDate("Last-Modified", -1) == new File(webDir, "kwong-pastry.css").lastModified().intdiv(1000) * 1000
  }

  def "a copy the browser already has is answered with 304 and no body, by ETag or by date"() {
    given:
      def first = get("/main-ormkorn.js", "gzip")
      def etag = first.getHeaderField("ETag")
      def lastModified = first.getHeaderField("Last-Modified")
    when:
      def byTag = get("/main-ormkorn.js", "gzip")
      byTag.setRequestProperty("If-None-Match", etag)
      def byDate = get("/main-ormkorn.js", "identity")
      byDate.setRequestProperty("If-Modified-Since", lastModified)
    then:
      first.responseCode == 200
      byTag.responseCode == 304
      byTag.getHeaderField("ETag") == etag
      byTag.getHeaderField("Vary") == "Accept-Encoding"
      byDate.responseCode == 304
  }

  def "a file changed by a new build is sent again"() {
    given:
      def file = new File(webDir, "kwong-pastry.css")
      def first = get("/kwong-pastry.css", null)
      def etag = first.getHeaderField("ETag")
      def lastModified = first.getHeaderField("Last-Modified")
      first.responseCode
      file.text = "body { color: tofu; }"
      file.lastModified = file.lastModified() + 5000
    when:
      def byTag = get("/kwong-pastry.css", null)
      byTag.setRequestProperty("If-None-Match", etag)
      def byDate = get("/kwong-pastry.css", null)
      byDate.setRequestProperty("If-Modified-Since", lastModified)
    then:
      byTag.responseCode == 200
      byTag.inputStream.text == "body { color: tofu; }"
      byTag.getHeaderField("ETag") != etag
      byDate.responseCode == 200
  }

  def "the index page is still never kept"() {
    when:
      def conn = get("/", null)
    then:
      conn.responseCode == 200
      conn.getHeaderField("Cache-Control") == "no-store, max-age=0"
  }
}
