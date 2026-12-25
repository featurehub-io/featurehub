package io.featurehub.mr.mcp.oauth

import io.featurehub.jersey.config.CacheJsonMapper
import spock.lang.Specification
import spock.lang.Timeout

import java.time.Clock
import java.time.Duration

class McpClientMetadataSpec extends Specification {
  McpClientMetadataDocuments documents
  List<InetAddress> fetchedFrom = []
  int fetches = 0
  Map<String, Object> served
  int status = 200

  static final String CLIENT = 'https://kwong-pastry.example/oauth/client.json'

  def setup() {
    documents = new McpClientMetadataDocuments()
    documents.resolver = { String host -> [InetAddress.getByName('93.184.216.34')] } as McpHostResolver
    served = [client_id: CLIENT, client_name: 'Kwong Pastry', redirect_uris: ['https://kwong-pastry.example/cb']]
    documents.transport = { URI url, InetAddress address, int max, Duration timeout ->
      fetches++
      fetchedFrom << address
      new kotlin.Pair(status, CacheJsonMapper.mapper.writeValueAsBytes(served))
    } as McpMetadataTransport
  }

  def "public addresses only"() {
    expect:
      PublicAddresses.INSTANCE.isPublic(InetAddress.getByName(address)) == ok
    where:
      address                    || ok
      '93.184.216.34'            || true
      '2606:4700::1111'          || true
      '127.0.0.1'                || false
      '10.1.2.3'                 || false
      '172.16.0.1'               || false
      '192.168.1.1'              || false
      '169.254.169.254'          || false
      '100.64.0.1'               || false
      '0.0.0.0'                  || false
      '224.0.0.1'                || false
      '198.18.0.1'               || false
      '::1'                      || false
      'fe80::1'                  || false
      'fd00::1'                  || false
      '::ffff:127.0.0.1'         || false
      '::ffff:10.0.0.1'          || false
      '64:ff9b::a9fe:a9fe'       || false
      '2001:db8::1'              || false
      '2002:a00:1::'             || false // 6to4, carrying 10.0.0.1
      '2002:5db8:d822::'         || false // 6to4 is deprecated, whichever IPv4 address it carries
      '2001:0:4136:e378::1'      || false // Teredo
  }

  def "which client ids may be fetched"() {
    expect:
      (documents.urlProblem(url) == null) == ok
    where:
      url                                                || ok
      CLIENT                                             || true
      'http://kwong-pastry.example/client.json'          || false
      'https://kwong-pastry.example'                     || false
      'https://kwong-pastry.example/'                    || false
      'https://kwong-pastry.example:8443/client.json'    || false
      'https://kwong-pastry.example:443/client.json'     || true
      'https://ling@kwong-pastry.example/client.json'    || false
      'https://kwong-pastry.example/a/../client.json'    || false
      'https://10.0.0.1/client.json'                     || false
      'https://[::1]/client.json'                        || false
      'https://kwong-pastry.example/c.json#x'            || false
  }

  def "a valid document is a client, fetched from the address that was checked, then cached"() {
    when:
      def client = documents.find(CLIENT)
      documents.find(CLIENT)
    then:
      client.name == 'Kwong Pastry'
      client.redirectUris == ['https://kwong-pastry.example/cb']
      client.fromMetadataDocument
      fetches == 1
      fetchedFrom == [InetAddress.getByName('93.184.216.34')]
  }

  def "a host with any private address is never fetched"() {
    given:
      documents.resolver = { String host -> [InetAddress.getByName('93.184.216.34'), InetAddress.getByName('10.0.0.5')] } as McpHostResolver
    expect:
      documents.find(CLIENT) == null
      fetches == 0
  }

  def "a document that doesn't describe itself properly isn't a client"() {
    given:
      served = document
    expect:
      documents.find(CLIENT) == null
    where:
      document << [
        [client_id: 'https://other.example/client.json', redirect_uris: ['https://kwong-pastry.example/cb']],
        [client_id: CLIENT],
        [client_id: CLIENT, redirect_uris: []],
        [client_id: CLIENT, redirect_uris: ['http://orm.example/cb']],
        [client_id: CLIENT, redirect_uris: ['https://kwong-pastry.example/cb'], token_endpoint_auth_method: 'private_key_jwt'],
        [client_id: CLIENT, redirect_uris: [42]],
      ]
  }

  def "a redirect isn't followed, and a document that isn't there isn't a client"() {
    given:
      status = code
    expect:
      documents.find(CLIENT) == null
    where:
      code << [301, 302, 404, 410]
  }

  def "a client whose site is having trouble is tried again shortly, not taken for one that isn't a client"() {
    given:
      status = code
    when:
      documents.find(CLIENT)
    then:
      thrown(McpClientUnavailable)
    when: "the site is well again, and its minute is up"
      status = 200
      documents.clock = Clock.offset(Clock.systemUTC(), Duration.ofSeconds(61))
    then:
      documents.find(CLIENT).name == 'Kwong Pastry'
    where:
      code << [429, 500, 502, 503]
  }

  def "a client whose host can't be looked up is tried again shortly, and its host isn't looked up again until then"() {
    given:
      def working = documents.resolver
      def lookups = 0
      documents.resolver = { String host -> lookups++; throw new UnknownHostException(host) } as McpHostResolver
    when:
      documents.find(CLIENT)
    then:
      thrown(McpClientUnavailable)
    when: "another client id on the host"
      documents.find('https://kwong-pastry.example/tofu.json')
    then:
      thrown(McpClientUnavailable)
      lookups == 1
    when: "lookups work again, and its minute is up"
      documents.resolver = working
      documents.clock = Clock.offset(Clock.systemUTC(), Duration.ofSeconds(61))
    then:
      documents.find(CLIENT).name == 'Kwong Pastry'
  }

  @Timeout(20)
  def "a lookup that never answers is given up on, so it doesn't hold a fetch slot"() {
    given:
      def release = new java.util.concurrent.CountDownLatch(1)
      documents.timeoutSeconds = 1
      documents.resolver = { String host -> release.await(15, java.util.concurrent.TimeUnit.SECONDS); [] } as McpHostResolver
    when:
      def started = System.nanoTime()
      documents.find(CLIENT)
    then:
      thrown(McpClientUnavailable)
      Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(8)
    cleanup:
      release.countDown()
  }

  def "a client with no name is named after its host"() {
    given:
      served = [client_id: CLIENT, redirect_uris: ['https://kwong-pastry.example/cb']]
    expect:
      documents.find(CLIENT).name == 'kwong-pastry.example'
  }

  def "when too many are being fetched, try again later"() {
    given:
      def busy = new McpClientMetadataDocuments()
      busy.resolver = documents.resolver
      // every slot is held by a fetch that hasn't finished
      def entered = new java.util.concurrent.CountDownLatch(4)
      def release = new java.util.concurrent.CountDownLatch(1)
      busy.transport = { URI url, InetAddress address, int max, Duration timeout ->
        entered.countDown(); release.await(10, java.util.concurrent.TimeUnit.SECONDS)
        new kotlin.Pair(200, CacheJsonMapper.mapper.writeValueAsBytes(served))
      } as McpMetadataTransport
      def threads = (1..4).collect { n ->
        Thread.start { busy.find("https://kwong-pastry.example/held/${n}.json".toString()) }
      }
      assert entered.await(10, java.util.concurrent.TimeUnit.SECONDS)
    when:
      busy.find(CLIENT)
    then:
      thrown(McpClientUnavailable)
    cleanup:
      release.countDown()
      threads*.join()
  }

  @Timeout(30)
  def "when every host lookup is in use, the client's host isn't taken for one that can't be reached"() {
    given: "lookups for other hosts holding all 32 of the lookup threads, from eight servers' worth of fetches"
      def release = new java.util.concurrent.CountDownLatch(1)
      def looking = new java.util.concurrent.CountDownLatch(32)
      def holders = (1..8).collect {
        def holder = new McpClientMetadataDocuments()
        holder.timeoutSeconds = 25
        holder.transport = documents.transport
        holder.resolver = { String host ->
          looking.countDown(); release.await(25, java.util.concurrent.TimeUnit.SECONDS); [InetAddress.getByName('93.184.216.34')]
        } as McpHostResolver
        holder
      }
      def threads = holders.withIndex().collectMany { holder, h ->
        (1..4).collect { n -> Thread.start { try { holder.find("https://orm-${h}-${n}.example/c.json".toString()) } catch (ignored) {} } }
      }
      assert looking.await(20, java.util.concurrent.TimeUnit.SECONDS)
    when: "a client's host needs looking up"
      documents.find(CLIENT)
    then:
      thrown(McpClientBusy)
    when: "the lookups are free again"
      release.countDown()
      threads*.join()
    then: "its host is looked up and fetched at once, not refused for a minute"
      documents.find(CLIENT).name == 'Kwong Pastry'
    cleanup:
      release.countDown()
  }

  def "when too many are being fetched, the client's site isn't taken for one that can't be reached"() {
    given:
      def busy = new McpClientMetadataDocuments()
      busy.resolver = documents.resolver
      busy.transport = documents.transport
      def entered = new java.util.concurrent.CountDownLatch(4)
      def release = new java.util.concurrent.CountDownLatch(1)
      def holding = { URI url, InetAddress address, int max, Duration timeout ->
        entered.countDown(); release.await(10, java.util.concurrent.TimeUnit.SECONDS)
        new kotlin.Pair(200, CacheJsonMapper.mapper.writeValueAsBytes(served))
      } as McpMetadataTransport
      busy.transport = holding
      def threads = (1..4).collect { n ->
        Thread.start { busy.find("https://lingling.example/held/${n}.json".toString()) }
      }
      assert entered.await(10, java.util.concurrent.TimeUnit.SECONDS)
    when:
      busy.find(CLIENT)
    then:
      thrown(McpClientBusy)
    when:
      release.countDown()
      threads*.join()
      busy.transport = documents.transport
    then:
      busy.find(CLIENT).name == 'Kwong Pastry'
  }

  def "a site that can't be reached isn't tried again for a while, for any client id on it"() {
    given:
      documents.transport = { URI url, InetAddress address, int max, Duration timeout ->
        fetches++
        throw new McpClientUnavailable('omu&co never answers')
      } as McpMetadataTransport
    when:
      documents.find(CLIENT)
    then:
      thrown(McpClientUnavailable)
      fetches == 1
    when: "another made-up path on the same site"
      documents.find('https://kwong-pastry.example/random/abu-chicken-kwong.json')
    then:
      thrown(McpClientUnavailable)
      fetches == 1
  }

  def "made-up names that resolve to an address that can't be reached aren't tried again for a while either"() {
    given: "a wildcard DNS entry: every name resolves to the same address, which never answers"
      documents.transport = { URI url, InetAddress address, int max, Duration timeout ->
        fetches++
        throw new McpClientUnavailable('the blackhole never answers')
      } as McpMetadataTransport
    when:
      documents.find('https://a1.blackhole.example/client.json')
    then:
      thrown(McpClientUnavailable)
      fetches == 1
    when: "another made-up name under it"
      documents.find('https://a2.blackhole.example/client.json')
    then:
      thrown(McpClientUnavailable)
      fetches == 1
  }

  def "a site whose certificate fails waits on its own, not every site sharing its address"() {
    given: "two sites on one address, one with a certificate that isn't for it"
      def broken = 'https://orm-broken.example/client.json'
      def good = documents.transport
      // a class rather than a closure, so the checked exception isn't wrapped on its way out
      documents.transport = new McpMetadataTransport() {
        kotlin.Pair<Integer, byte[]> get(URI url, InetAddress address, int max, Duration timeout) {
          if (url.host == 'orm-broken.example') {
            fetches++
            throw new javax.net.ssl.SSLHandshakeException('No subject alternative DNS name matching orm-broken.example')
          }
          good.get(url, address, max, timeout)
        }
      }
    when:
      documents.find(broken)
    then:
      thrown(McpClientUnavailable)
      fetches == 1
    when: "the healthy site on the same address"
      def client = documents.find(CLIENT)
    then: "is fetched"
      client.name == 'Kwong Pastry'
      fetches == 2
    when: "another client id on the broken site"
      documents.find('https://orm-broken.example/other.json')
    then: "waits, without being fetched again"
      thrown(McpClientUnavailable)
      fetches == 2
  }

  def "turned off, no client id is fetched"() {
    given:
      documents.enabled = false
    expect:
      documents.find(CLIENT) == null
      fetches == 0
  }

  @Timeout(20)
  def "a site that answers a byte at a time, during the TLS handshake, is given up on once the time is up"() {
    given: "a site that starts a TLS record and then sends it very slowly, never quiet for long enough to time out"
      def server = new ServerSocket(0, 1, InetAddress.loopbackAddress)
      def site = Thread.startDaemon {
        try {
          server.accept().withCloseable { socket ->
            def out = socket.outputStream
            out.write([0x16, 0x03, 0x03, 0x3f, 0x00] as byte[])
            for (int i = 0; i < 100; i++) {
              out.write(2)
              out.flush()
              Thread.sleep(100)
            }
          }
        } catch (IOException ignored) {
          // the fetch closed its end
        }
      }
    when:
      def started = System.nanoTime()
      new SocketMetadataTransport(server.localPort).get(new URI('https://kwong-pastry.example/client.json'),
        InetAddress.loopbackAddress, 1024, Duration.ofSeconds(1))
    then:
      thrown(McpClientUnavailable)
      Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(5)
    cleanup:
      server?.close()
      site?.join(2000)
  }
}
