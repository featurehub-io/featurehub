package io.featurehub.jersey

import jakarta.ws.rs.GET
import jakarta.ws.rs.Path
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path as NioPath

class AdminAppStaticHttpHandlerTraversalSpec extends Specification {
  @Path("/info/ling")
  static class InfoResource {
    @GET
    String info() { "always-wonder" }
  }

  NioPath root
  NioPath docs
  FeatureHubJerseyHost host
  int port

  def setup() {
    root = Files.createTempDirectory("kwong-pastry")
    docs = Files.createDirectory(root.resolve("www"))
    Files.writeString(docs.resolve("index.html"), '<html><head><base href="/"></head><body>orm-home</body></html>')
    Files.writeString(docs.resolve("main.js"), "keep-silent")
    Files.createDirectory(docs.resolve("sub"))
    Files.writeString(docs.resolve("sub/index.html"), "sub-index")
    // sibling of the docroot that shares its prefix, and a file outside it
    Files.writeString(root.resolve("secret.txt"), "TOP-SECRET-CHAGO")
    Files.createDirectory(root.resolve("www-private"))
    Files.writeString(root.resolve("www-private/secret.txt"), "TOP-SECRET-SIBLING")

    System.setProperty("web.asset.location", docs.toString())
    System.setProperty("run.nginx", "true")
    port = new ServerSocket(0).withCloseable { it.localPort }
    host = new FeatureHubJerseyHost(new ResourceConfig(InfoResource))
    host.gracePeriod = 1
    host.start(port)
  }

  def cleanup() {
    // 1.10.x has no way to stop a host, so it is left running
    System.clearProperty("web.asset.location")
    System.clearProperty("run.nginx")
    root?.toFile()?.deleteDir()
  }

  // raw socket so the client cannot normalise the path for us
  String raw(String path, String method = "GET") {
    new Socket("127.0.0.1", port).withCloseable { s ->
      s.soTimeout = 5000
      s.outputStream.write("${method} ${path} HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".getBytes("ISO-8859-1"))
      s.outputStream.flush()
      new String(s.inputStream.readAllBytes(), "UTF-8")
    }
  }

  def "symlinks inside the docroot that point outside it are not followed"() {
    given:
      Files.createSymbolicLink(docs.resolve("link.txt"), root.resolve("secret.txt"))
      Files.createSymbolicLink(docs.resolve("linkdir"), root.resolve("www-private"))
      Files.createDirectory(docs.resolve("evil"))
      Files.createSymbolicLink(docs.resolve("evil/index.html"), root.resolve("secret.txt"))
    expect:
      !raw("/link.txt").contains("TOP-SECRET")
      !raw("/linkdir/secret.txt").contains("TOP-SECRET")
      !raw("/evil/").contains("TOP-SECRET")
  }

  def "sanity: served files and jersey routes work"() {
    expect:
      raw("/main.js").contains("keep-silent")
      raw("/sub/").contains("sub-index")
      raw("/info/ling").contains("always-wonder")
  }

  @Unroll
  def "traversal attempt #path never returns content from outside the docroot"() {
    when:
      def body = raw(path)
    then:
      !body.contains("TOP-SECRET")
    where:
      path << [
        "/../secret.txt",
        "/%2e%2e/secret.txt",
        "/%2E%2E/secret.txt",
        "/%2e%2e%2fsecret.txt",
        "/..%2fsecret.txt",
        "/%252e%252e/secret.txt",
        "/sub/../../secret.txt",
        "/sub/%2e%2e/%2e%2e/secret.txt",
        "/..\\secret.txt",
        "/%2e%2e%5csecret.txt",
        "/..;/secret.txt",
        "/.%2e/secret.txt",
        "/%c0%ae%c0%ae/secret.txt",
        "/%00/../secret.txt",
        "/main.js%00/../../secret.txt",
        "//secret.txt",
        "/../www-private/secret.txt",
        "/www/../www-private/secret.txt",
        "/./../secret.txt",
        "/%2e/%2e%2e/secret.txt",
        "http://localhost/../secret.txt",
        "/info/../../secret.txt",
        "/mr-api/../../secret.txt",
        "/%2e%2e",
        "/..",
      ]
  }
}
