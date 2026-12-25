package io.featurehub.mr.mcp.oauth

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.jersey.config.CacheJsonMapper
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.Semaphore
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/** a client's metadata document couldn't be fetched now: try again later (503) */
open class McpClientUnavailable(message: String) : RuntimeException(message)

/**
 * This server is busy with other clients' documents (every fetch or lookup it allows is in use), so nothing was
 * learnt about this client's site: it isn't marked as unreachable
 */
class McpClientBusy(message: String) : McpClientUnavailable(message)

/** fetches a document over https from one address, which has already been checked */
fun interface McpMetadataTransport {
  /** @return the status and body, the body no longer than [maxBytes] */
  fun get(url: URI, address: InetAddress, maxBytes: Int, timeout: Duration): Pair<Int, ByteArray>
}

fun interface McpHostResolver {
  fun resolve(host: String): List<InetAddress>
}

/** addresses on the public internet: never this machine, its network, or anything reserved */
object PublicAddresses {
  private fun inRange(address: ByteArray, prefix: ByteArray, bits: Int): Boolean {
    if (address.size != prefix.size) return false
    var remaining = bits
    var i = 0
    while (remaining > 0) {
      val mask = if (remaining >= 8) 0xff else (0xff shl (8 - remaining)) and 0xff
      if ((address[i].toInt() and mask) != (prefix[i].toInt() and mask)) return false
      remaining -= 8
      i++
    }
    return true
  }

  private fun v4(vararg b: Int) = ByteArray(4) { b.getOrElse(it) { 0 }.toByte() }

  private val refusedV4 = listOf(
    v4(0) to 8, v4(10) to 8, v4(100, 64) to 10, v4(127) to 8, v4(169, 254) to 16, v4(172, 16) to 12,
    v4(192, 0, 0) to 24, v4(192, 0, 2) to 24, v4(192, 88, 99) to 24, v4(192, 168) to 16, v4(198, 18) to 15,
    v4(198, 51, 100) to 24, v4(203, 0, 113) to 24, v4(224) to 4, v4(240) to 4,
  )

  fun isPublic(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
      address.isSiteLocalAddress || address.isMulticastAddress) return false
    val bytes = address.address
    return when (address) {
      is Inet4Address -> refusedV4.none { (prefix, bits) -> inRange(bytes, prefix, bits) }
      is Inet6Address -> {
        // an IPv4 address inside IPv6 (mapped ::ffff:0:0/96, NAT64 64:ff9b::/96) is judged as that address
        val embedded = if (inRange(bytes, ByteArray(16).also { it[10] = -1; it[11] = -1 }, 96) ||
          inRange(bytes, byteArrayOf(0, 0x64, -1, -101, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), 96)) {
          InetAddress.getByAddress(bytes.copyOfRange(12, 16))
        } else null
        when {
          embedded != null -> isPublic(embedded)
          (bytes[0].toInt() and 0xfe) == 0xfc -> false // unique local fc00::/7
          // 6to4 2002::/16 and Teredo 2001::/32 carry an IPv4 address a relay may reach: both are deprecated, so refused
          bytes[0].toInt() == 0x20 && bytes[1].toInt() == 0x02 -> false
          bytes[0].toInt() == 0x20 && bytes[1].toInt() == 0x01 && bytes[2].toInt() == 0 && bytes[3].toInt() == 0 -> false
          bytes[0].toInt() == 0x20 && bytes[1].toInt() == 0x01 && bytes[2].toInt() == 0x0d && (bytes[3].toInt() and 0xff) == 0xb8 -> false // 2001:db8::/32
          (bytes[0].toInt() and 0xe0) != 0x20 -> false // only global unicast 2000::/3
          else -> true
        }
      }
      else -> false
    }
  }
}

/** an HTTP/1.0 GET over TLS to the checked address, verifying the certificate against the URL's host */
class SocketMetadataTransport @JvmOverloads constructor(private val port: Int = 443) : McpMetadataTransport {
  companion object {
    /** closes the sockets of fetches that have run out of time */
    private val closer = ScheduledThreadPoolExecutor(1) { Thread(it, "mcp-metadata-closer").apply { isDaemon = true } }
      .apply { removeOnCancelPolicy = true }
  }

  /**
   * All of it, connecting and the TLS handshake included, takes no longer than [timeout]. The socket's own timeout
   * only limits each read, so a site sending a byte at a time would hold the fetch for as long as it liked: closing
   * the socket ends whatever it is waiting on.
   */
  override fun get(url: URI, address: InetAddress, maxBytes: Int, timeout: Duration): Pair<Int, ByteArray> {
    val deadline = System.nanoTime() + timeout.toNanos()
    Socket().use { plain ->
      val close = closer.schedule({ plain.close() }, timeout.toNanos(), TimeUnit.NANOSECONDS)
      try {
        return fetch(plain, url, address, maxBytes, timeout, deadline)
      } catch (e: IOException) {
        // whatever closing the socket looked like to what was using it
        if (System.nanoTime() >= deadline) throw McpClientUnavailable("the client's metadata took too long")
        throw e
      } finally {
        close.cancel(false)
      }
    }
  }

  private fun fetch(plain: Socket, url: URI, address: InetAddress, maxBytes: Int, timeout: Duration,
                    deadline: Long): Pair<Int, ByteArray> {
    val millis = timeout.toMillis().toInt()
    plain.connect(InetSocketAddress(address, port), millis)
    plain.soTimeout = millis
    val ssl = SSLContext.getDefault().socketFactory.createSocket(plain, url.host, port, true) as SSLSocket
    ssl.use {
      ssl.sslParameters = ssl.sslParameters.apply {
        endpointIdentificationAlgorithm = "HTTPS"
        serverNames = listOf(SNIHostName(url.host))
      }
      ssl.startHandshake()
      val path = (url.rawPath.ifEmpty { "/" }) + (url.rawQuery?.let { "?$it" } ?: "")
      // HTTP/1.0: the body is whatever comes before the connection closes, never chunked
      ssl.outputStream.write(("GET $path HTTP/1.0\r\nHost: ${url.host}\r\nAccept: application/json\r\n" +
        "User-Agent: FeatureHub\r\nConnection: close\r\n\r\n").toByteArray(StandardCharsets.US_ASCII))
      ssl.outputStream.flush()

      val limit = maxBytes + 16 * 1024
      val out = ByteArrayOutputStream()
      val buffer = ByteArray(8192)
      val input = ssl.inputStream
      while (true) {
        if (System.nanoTime() > deadline) throw McpClientUnavailable("the client's metadata took too long")
        val read = input.read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
        if (out.size() > limit) throw IllegalStateException("the client's metadata document is too large")
      }
      val all = out.toByteArray()
      val split = indexOf(all, "\r\n\r\n".toByteArray())
      if (split < 0) throw IllegalStateException("not an HTTP response")
      val statusLine = String(all, 0, all.indexOf('\r'.code.toByte()), StandardCharsets.ISO_8859_1)
      val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IllegalStateException("no status")
      val body = all.copyOfRange(split + 4, all.size)
      if (body.size > maxBytes) throw IllegalStateException("the client's metadata document is too large")
      return status to body
    }
  }

  private fun indexOf(data: ByteArray, target: ByteArray): Int {
    outer@ for (i in 0..data.size - target.size) {
      for (j in target.indices) if (data[i + j] != target[j]) continue@outer
      return i
    }
    return -1
  }
}

/**
 * Clients identified by the URL of a metadata document they publish (an MCP client ID metadata document), so they
 * don't need to register. The document is fetched only from a public address over https on port 443, with no
 * redirects, a short timeout and a size cap, a few at a time; a document (or a failure) is cached.
 */
class McpClientMetadataDocuments {
  @ConfigKey("mcp.client-id-metadata.enabled")
  var enabled: Boolean? = true

  @ConfigKey("mcp.client-id-metadata.cache-minutes")
  var cacheMinutes: Long? = 60

  @ConfigKey("mcp.client-id-metadata.concurrent-fetches")
  var concurrentFetches: Int? = 4

  /** how long looking up the client's host, and then fetching its document, may each take */
  @ConfigKey("mcp.client-id-metadata.timeout-seconds")
  var timeoutSeconds: Long? = 5

  var transport: McpMetadataTransport = SocketMetadataTransport()
  var resolver: McpHostResolver = McpHostResolver { InetAddress.getAllByName(it).toList() }
  var clock: Clock = Clock.systemUTC()

  companion object {
    const val MAX_URL = 2000
    const val MAX_BYTES = 32 * 1024
    const val MAX_CACHED = 1000
    private val failureCache = Duration.ofMinutes(5)
    /** how long a host that couldn't be reached is not tried again, for any client id on it */
    private val unreachableCache = Duration.ofMinutes(1)
    private val log: Logger = LoggerFactory.getLogger(McpClientMetadataDocuments::class.java)
    private val mapper = CacheJsonMapper.mapper

    /**
     * Host names are looked up here, so one that takes too long can be given up on: Java has no time limit for it, and
     * it can't be interrupted. Limited, as the lookups given up on carry on until the resolver itself gives up.
     */
    private val lookups = ThreadPoolExecutor(0, 32, 30, TimeUnit.SECONDS, SynchronousQueue()) {
      Thread(it, "mcp-metadata-lookup").apply { isDaemon = true }
    }
  }

  init {
    DeclaredConfigResolver.resolve(this)
  }

  private val fetches = Semaphore((concurrentFetches ?: 4).coerceAtLeast(1))

  private data class Cached(val client: McpClient?, val until: Instant)

  private val cache = ConcurrentHashMap<String, Cached>()

  /**
   * Hosts that couldn't be reached, by name and by the address they resolved to: otherwise a stream of client ids at
   * random paths on a host that never answers, or on made-up names under a wildcard DNS entry, would hold every fetch
   * slot, each until it times out
   */
  private val unreachable = ConcurrentHashMap<String, Instant>()

  fun isMetadataUrl(clientId: String) = clientId.startsWith("https://", ignoreCase = true)

  /** why this can't be a client id metadata URL, or null when it can */
  fun urlProblem(clientId: String): String? {
    if (clientId.length > MAX_URL) return "the client id is too long"
    val uri = try {
      URI(clientId)
    } catch (e: Exception) {
      return "the client id isn't a URL"
    }
    return when {
      !uri.scheme.equals("https", ignoreCase = true) -> "the client id must be an https URL"
      uri.host.isNullOrEmpty() -> "the client id needs a host"
      uri.port != -1 && uri.port != 443 -> "the client id must use the standard https port"
      uri.rawUserInfo != null || uri.rawFragment != null -> "the client id can't have a user name or fragment"
      uri.rawPath.isNullOrEmpty() || uri.rawPath == "/" -> "the client id must have a path"
      uri.rawPath.split('/').any { it == "." || it == ".." } -> "the client id can't have . or .. in its path"
      uri.host.contains(':') || uri.host.all { it.isDigit() || it == '.' } -> "the client id must use a host name"
      else -> null
    }
  }

  /**
   * The client described at [clientId], or null when it isn't a usable document.
   * @throws McpClientUnavailable when it can't be fetched now
   */
  fun find(clientId: String): McpClient? {
    if (enabled != true || urlProblem(clientId) != null) return null
    val now = clock.instant()
    cache[clientId]?.takeIf { it.until.isAfter(now) }?.let { return it.client }

    val host = URI(clientId).host.lowercase()
    unreachable[host]?.let { until ->
      if (until.isAfter(now)) throw McpClientUnavailable("the client's site couldn't be reached just now")
      unreachable.remove(host, until)
    }

    if (!fetches.tryAcquire()) throw McpClientBusy("too many client metadata documents are being fetched")
    val client = try {
      fetch(clientId)
    } catch (e: McpClientBusy) {
      throw e
    } catch (e: McpClientUnavailable) {
      markUnreachable(host, now)
      throw e
    } catch (e: Exception) {
      log.info("mcp: client metadata at {} refused: {}", clientId, e.message)
      null
    } finally {
      fetches.release()
    }

    if (cache.size >= MAX_CACHED) {
      cache.entries.removeIf { !it.value.until.isAfter(now) }
      if (cache.size >= MAX_CACHED) cache.clear()
    }
    cache[clientId] = Cached(client, now.plus(if (client != null) Duration.ofMinutes(cacheMinutes ?: 60) else failureCache))
    return client
  }

  private fun markUnreachable(key: String, now: Instant) {
    if (unreachable.size >= MAX_CACHED) {
      unreachable.entries.removeIf { !it.value.isAfter(now) }
      if (unreachable.size >= MAX_CACHED) unreachable.clear()
    }
    unreachable[key] = now.plus(unreachableCache)
  }

  private fun fetch(clientId: String): McpClient? {
    val url = URI(clientId)
    val addresses = resolve(url.host)
    // every address must be public, so the one connected to is too
    if (addresses.isEmpty() || addresses.any { !PublicAddresses.isPublic(it) }) {
      throw IllegalStateException("its host isn't on the public internet")
    }
    val address = addresses.first()
    val addressKey = "address:" + address.hostAddress
    val now = clock.instant()
    unreachable[addressKey]?.let { until ->
      if (until.isAfter(now)) throw McpClientUnavailable("the client's site couldn't be reached just now")
      unreachable.remove(addressKey, until)
    }
    val (status, body) = try {
      transport.get(url, address, MAX_BYTES, Duration.ofSeconds(timeoutSeconds ?: 5))
    } catch (e: javax.net.ssl.SSLException) {
      // the address answered, but its certificate isn't good for this host: other sites may share the address, so
      // only this host waits (find marks it)
      throw McpClientUnavailable("the client's site's certificate couldn't be verified")
    } catch (e: java.net.SocketTimeoutException) {
      markUnreachable(addressKey, now)
      throw McpClientUnavailable("the client's metadata took too long")
    } catch (e: java.io.IOException) {
      markUnreachable(addressKey, now)
      throw McpClientUnavailable("the client's metadata couldn't be fetched")
    } catch (e: McpClientUnavailable) {
      markUnreachable(addressKey, now)
      throw e
    }
    // the site is having trouble, which says nothing about whether this is a client
    if (status == 429 || status in 500..599) throw McpClientUnavailable("the client's site answered $status")
    // redirects aren't followed: the document must be at the client id itself
    if (status != 200) throw IllegalStateException("status $status")
    return document(clientId, mapper.readTree(body))
  }

  /**
   * A lookup that fails may be the resolver's trouble rather than a host that doesn't exist (Java doesn't say which),
   * so it is one to try again later, never a client FeatureHub doesn't know.
   */
  private fun resolve(host: String): List<InetAddress> {
    val lookup = try {
      lookups.submit(Callable { resolver.resolve(host) })
    } catch (e: RejectedExecutionException) {
      throw McpClientBusy("too many client hosts are being looked up")
    }
    try {
      return lookup.get(timeoutSeconds ?: 5, TimeUnit.SECONDS)
    } catch (e: TimeoutException) {
      throw McpClientUnavailable("looking up the client's host took too long")
    } catch (e: ExecutionException) {
      throw McpClientUnavailable("the client's host couldn't be looked up")
    }
  }

  /** the client a document describes, or null if it isn't a valid one for this client id */
  fun document(clientId: String, doc: JsonNode?): McpClient? {
    if (doc == null || !doc.isObject) return null
    if (doc.get("client_id")?.asText() != clientId) return null
    doc.get("token_endpoint_auth_method")?.let { if (it.asText() != "none") return null }
    val redirects = doc.get("redirect_uris")?.takeIf { it.isArray } ?: return null
    if (redirects.size() < 1 || redirects.size() > McpClientRegistrations.MAX_REDIRECTS) return null
    val uris = redirects.map { if (it.isTextual) it.asText() else return null }
    if (uris.any { McpRedirects.problem(it) != null }) return null
    val name = doc.get("client_name")?.takeIf { it.isTextual }?.asText()?.trim()
      ?.takeIf { it.isNotEmpty() && it.length <= McpClientRegistrations.MAX_NAME } ?: URI(clientId).host
    return McpClient(clientId, name, uris, true)
  }
}
