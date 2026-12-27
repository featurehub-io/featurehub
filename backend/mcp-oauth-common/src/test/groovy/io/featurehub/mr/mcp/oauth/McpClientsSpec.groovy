package io.featurehub.mr.mcp.oauth

import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpAuthorisationApi
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpClientPolicy
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpSigningKey
import io.featurehub.jersey.config.CacheJsonMapper
import spock.lang.Specification

import java.time.Duration

class McpClientsSpec extends Specification {
  McpAuthorisationApi api = Mock()
  McpClientRegistrations registrations

  static McpSigningKey key(String id) { new McpSigningKey(id, (id * 40).bytes) }

  def setup() {
    api.signingKeys() >> [key('kwong')]
    registrations = new McpClientRegistrations(api)
  }

  def "which redirect URIs a client may register"() {
    expect:
      (McpRedirects.INSTANCE.problem(uri) == null) == ok
    where:
      uri                                              || ok
      'https://claude.ai/api/mcp/auth_callback'        || true
      'http://localhost:33418/callback'                || true
      'http://127.0.0.1/cb'                            || true
      'http://[::1]:9000/cb'                           || true
      'cursor://anysphere.cursor-mcp/oauth/callback'   || true
      'com.kwongpastry.app:/oauth/callback'            || true
      'kwongpastry:callback'                           || false
      'kwongpastry:'                                   || false
      'http://orm.example/callback'                    || false
      'https://claude.ai/cb#frag'                      || false
      'https://ling:pw@claude.ai/cb'                   || false
      'javascript:alert(1)'                            || false
      'data:text/html,x'                               || false
      'file:///etc/passwd'                             || false
      '/relative/callback'                             || false
      'https:///no-host'                               || false
      'not a uri'                                      || false
      'https://claude.ai/' + ('x' * 1000)              || false
  }

  def "a loopback redirect may use any port, everything else must match exactly"() {
    expect:
      McpRedirects.INSTANCE.allowed(registered, given) == ok
    where:
      registered                              | given                                    || ok
      ['https://claude.ai/cb']                | 'https://claude.ai/cb'                   || true
      ['https://claude.ai/cb']                | 'https://claude.ai/cb/'                  || false
      ['https://claude.ai/cb']                | 'https://claude.ai/cb?x=1'               || false
      ['https://claude.ai/cb']                | 'https://evil.example/cb'                || false
      ['http://127.0.0.1/callback']           | 'http://127.0.0.1:51234/callback'        || true
      ['http://localhost:8000/callback']      | 'http://localhost:9999/callback'         || true
      ['http://localhost/callback']           | 'http://127.0.0.1:9999/callback'         || false
      ['http://localhost/callback']           | 'http://localhost:9999/other'            || false
      ['http://localhost/callback']           | 'http://localhost.evil.example/callback' || false
      ['cursor://anysphere/cb']               | 'cursor://anysphere/cb'                  || true
  }

  def "a local redirect is one to the person's own computer: loopback or localhost, not an app's link or https to an IP address"() {
    expect:
      McpRedirects.INSTANCE.isLocal(redirect) == local
      new McpClient('fhc_x', 'Orm', [redirect], false).info(redirect).local == local
    where:
      redirect                                    || local
      'http://127.0.0.1:4000/cb'                  || true
      'http://[::1]:4000/cb'                      || true
      'http://localhost:4000/cb'                  || true
      'https://localhost:4000/cb'                 || true
      'https://kwong.localhost/cb'                || true
      'https://127.0.0.1/cb'                      || true
      // an app's link opens whatever app claims its scheme, which may be a browser that sends it on to a website
      'cursor://anysphere.cursor-mcp/oauth/cb'    || false
      'vscode:/callback'                          || false
      'x-safari-https://chago.example/cb'         || false
      'googlechromes://chago.example/cb'          || false
      'fwend-browser://localhost/cb'              || false
      // nothing verified, but somewhere else: a server anyone could run
      'https://93.184.216.34/cb'                  || false
      'https://0x5db8d822/cb'                     || false
      'https://[2606:4700::1111]/cb'              || false
      'https://10.0.0.5/cb'                       || false
      // verified, so not local either
      'https://claude.ai/api/mcp/auth_callback'   || false
  }

  def "a client that receives access through an app's link is known by that link's scheme, which is kept with it"() {
    when:
      def info = new McpClient('fhc_x', 'Orm', [redirect], false).info(redirect)
    then:
      info.appScheme == scheme
      info.redirectHost == host
    and: "the scheme is read back from what a session keeps"
      new McpClientInfo('fhc_x', 'Orm', null, host, false).appScheme == scheme
    where:
      redirect                                    || scheme           | host
      'cursor://anysphere.cursor-mcp/oauth/cb'    || 'cursor'         | 'cursor://anysphere.cursor-mcp'
      'VSCode:/callback'                          || 'vscode'         | 'vscode:'
      'x-safari-https://chago.example/cb'         || 'x-safari-https' | 'x-safari-https://chago.example'
      'googlechromes://chago.example/cb'          || 'googlechromes'  | 'googlechromes://chago.example'
      'cursor://10.0.0.5/cb'                      || 'cursor'         | 'cursor://10.0.0.5'
      'http://127.0.0.1:4000/cb'                  || null             | '127.0.0.1'
      'https://[::1]/cb'                          || null             | '[::1]'
      'https://claude.ai/cb'                      || null             | 'claude.ai'
  }

  def "with the allowlist, an app's link connects only when superusers trust its scheme; allowing local assistants is only for this computer"() {
    given:
      def info = new McpClient('fhc_x', 'Orm', [redirect], false).info(redirect)
      def policy = new McpPolicy(McpAccessMode.EVERYONE, Duration.ofDays(1), Duration.ofMinutes(30),
        McpClientPolicy.ALLOWLIST, ['claude.ai'] as Set, McpProductionWrites.DENY, allowLocal, trusted as Set)
    expect:
      policy.allowsClient(info) == allowed
    and: "with ANY, every one of them may connect"
      new McpPolicy(McpAccessMode.EVERYONE, Duration.ofDays(1), Duration.ofMinutes(30), McpClientPolicy.ANY,
        [] as Set, McpProductionWrites.DENY).allowsClient(info)
    where:
      redirect                                    | allowLocal | trusted              || allowed
      // a browser's scheme, which opens a website
      'x-safari-https://chago.example/cb'         | true       | []                   || false
      'x-safari-https://chago.example/cb'         | true       | ['cursor']           || false
      'googlechromes://chago.example/cb'          | true       | ['cursor', 'vscode'] || false
      // a scheme nobody has heard of
      'fwend-browser://localhost/cb'              | true       | []                   || false
      'fwend-browser://localhost/cb'              | true       | ['fwend']            || false
      // an editor's scheme: only once it is trusted
      'cursor://anysphere.cursor-mcp/oauth/cb'    | true       | []                   || false
      'cursor://anysphere.cursor-mcp/oauth/cb'    | false      | ['cursor']           || true
      'Cursor://anysphere.cursor-mcp/oauth/cb'    | false      | ['cursor']           || true
      'cursor://10.0.0.5/cb'                      | false      | ['cursor']           || true
      'vscode:/callback'                          | false      | ['vscode']           || true
      'vscode:/callback'                          | true       | ['cursor']           || false
      // this computer: only with local assistants allowed, whatever schemes are trusted
      'http://127.0.0.1:4000/cb'                  | true       | []                   || true
      'https://kwong.localhost/cb'                | true       | []                   || true
      'http://127.0.0.1:4000/cb'                  | false      | ['cursor']           || false
      // somewhere else, verified as nothing
      'https://93.184.216.34/cb'                  | true       | ['cursor']           || false
  }

  def "only http or https to this computer is certainly on it; an app's link is what its app opens, whatever its host"() {
    expect:
      McpRedirects.INSTANCE.isThisComputer(redirect) == here
      McpRedirects.INSTANCE.appLink(redirect) == link
    where:
      redirect                                   || here  | link
      'http://127.0.0.1:4000/cb'                 || true  | null
      'https://localhost:4000/cb'                || true  | null
      'https://93.184.216.34/cb'                 || false | null
      'https://claude.ai/cb'                     || false | null
      'cursor://anysphere.cursor-mcp/oauth/cb'   || false | 'cursor://anysphere.cursor-mcp'
      'VSCode:/callback'                         || false | 'vscode:'
      'x-safari-https://chago.example/cb'        || false | 'x-safari-https://chago.example'
      'fwend-browser://localhost/cb'             || false | 'fwend-browser://localhost'
      'javascript:alert(1)'                      || false | null
      null                                       || false | null
  }

  def "a client sending its code over https is known to be that site; a local one is known to be nothing"() {
    given:
      def client = new McpClient('fhc_x', 'Claude', [], viaDocument)
    when:
      def info = client.info(redirect)
    then:
      info.clientIdentifier == identifier
      info.redirectHost == host
      info.redirectVerified == verified
    where:
      viaDocument | redirect                                     || identifier | host                     | verified
      false       | 'https://claude.ai/api/mcp/auth_callback'    || 'claude.ai' | 'claude.ai'             | true
      true        | 'https://claude.ai/api/mcp/auth_callback'    || 'fhc_x'     | 'claude.ai'             | true
      false       | 'http://127.0.0.1:4000/cb'                   || null        | '127.0.0.1'             | false
      true        | 'cursor://anysphere.cursor-mcp/oauth/cb'     || null        | 'cursor://anysphere.cursor-mcp' | false
      // https, but to whatever is listening on someone's machine or network
      false       | 'https://localhost:4000/cb'                  || null        | 'localhost'             | false
      true        | 'https://kwong.localhost/cb'                 || null        | 'kwong.localhost'       | false
      false       | 'https://127.0.0.1/cb'                       || null        | '127.0.0.1'             | false
      false       | 'https://10.0.0.7/cb'                        || null        | '10.0.0.7'              | false
      // the hex form a browser also reads as 127.0.0.1 (java.net.URI finds no host at all in dotted ones like 0x7f.0.0.1)
      false       | 'https://0x7f000001/cb'                      || null        | '0x7f000001'            | false
      false       | 'https://0X7F000001/cb'                      || null        | '0x7f000001'            | false
      // a host name that only starts like one is verifiable
      false       | 'https://0xcafe.example/cb'                  || '0xcafe.example' | '0xcafe.example'   | true
      false       | 'https://[::1]/cb'                           || null        | '[::1]'                 | false
  }

  def "a registered client id holds its registration, and any change to it is refused"() {
    when:
      def client = registrations.register('Claude', ['https://claude.ai/api/mcp/auth_callback', 'http://localhost/cb'])
    then:
      client.clientId.startsWith('fhc_')
      registrations.registered(client.clientId) == client
    and:
      registrations.registered(client.clientId + 'x') == null
      registrations.registered(client.clientId.replaceFirst('fhc_.', 'fhc_A')) == null
      registrations.registered('fhc_' + forged(client.clientId)) == null
      registrations.registered('https://claude.ai/client.json') == null
  }

  def "a registration made for an audience keeps it in the client id, and it can't be changed to another"() {
    when:
      def client = registrations.register('Claude', ['https://claude.ai/api/mcp/auth_callback'], 'kohn-kaen')
      def none = registrations.register('Claude', ['https://claude.ai/api/mcp/auth_callback'])
    then:
      registrations.registered(client.clientId).audience == 'kohn-kaen'
      registrations.registered(client.clientId) == client
      registrations.registered(none.clientId).audience == null
    and: 'its own payload, decoded and encoded again unchanged, is still accepted, so only the audience differs below'
      registrations.registered('fhc_' + withAudience(client.clientId, 'kohn-kaen')) == client
    and: 'the same signature on its payload with only the audience changed is refused'
      registrations.registered('fhc_' + withAudience(client.clientId, 'isaan')) == null
  }

  /** the client id's own payload with only its audience changed, under the original signature */
  static String withAudience(String clientId, String audience) {
    def dot = clientId.indexOf('.')
    def mac = clientId.substring(dot)
    Map<String, Object> fields = CacheJsonMapper.mapper.readValue(
      Base64.urlDecoder.decode(clientId.substring('fhc_'.length(), dot)), LinkedHashMap)
    fields.a = audience
    def payload = Base64.urlEncoder.withoutPadding().encodeToString(CacheJsonMapper.mapper.writeValueAsBytes(fields))
    return payload + mac
  }

  /** the same signature on a payload naming the attacker's redirect */
  static String forged(String clientId) {
    def mac = clientId.substring(clientId.indexOf('.'))
    def payload = Base64.urlEncoder.withoutPadding().encodeToString(CacheJsonMapper.mapper.writeValueAsBytes(
      [n: 'Claude', r: ['https://chago.example/cb'], t: 1]))
    return payload + mac
  }

  def "a client id signed with a key this server doesn't have (any more) is refused"() {
    given:
      def other = Mock(McpAuthorisationApi)
      other.signingKeys() >> [key('orm')]
      def elsewhere = new McpClientRegistrations(other).register('Claude', ['https://claude.ai/cb'])
    expect:
      registrations.registered(elsewhere.clientId) == null
  }

  def "an older key still checks what it signed"() {
    given:
      def older = new McpClientRegistrations(Stub(McpAuthorisationApi) { signingKeys() >> [key('uni')] })
        .register('Claude', ['https://claude.ai/cb'])
      def rotated = new McpClientRegistrations(Stub(McpAuthorisationApi) { signingKeys() >> [key('kwong'), key('uni')] })
    expect:
      rotated.registered(older.clientId)?.name == 'Claude'
  }

  def "a registration with a bad redirect, too many, or a long name is refused"() {
    when:
      registrations.register(name, redirects)
    then:
      thrown(IllegalArgumentException)
    where:
      name        | redirects
      'Claude'    | []
      'Claude'    | ['http://orm.example/cb']
      'Claude'    | (1..11).collect { "https://claude.ai/cb$it".toString() }
      'x' * 101   | ['https://claude.ai/cb']
      'Claude'    | (1..10).collect { 'https://claude.ai/' + ('y' * 400) }
  }

  def "with no name a client is just an AI assistant"() {
    expect:
      registrations.register(null, ['https://claude.ai/cb']).name == 'AI assistant'
  }
}
