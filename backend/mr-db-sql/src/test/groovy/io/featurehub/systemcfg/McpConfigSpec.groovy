package io.featurehub.systemcfg

import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpClientPolicy
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpSessionApi
import io.featurehub.mr.model.UpdatedSystemConfig
import org.glassfish.hk2.api.IterableProvider
import spock.lang.Specification

import java.time.Duration

class McpConfigSpec extends Specification {
  McpConfig config = new McpConfig(Mock(IterableProvider))

  String check(String key, Object value) {
    return config.presaveUpdateCheck([new UpdatedSystemConfig().key(key).value(value)], UUID.randomUUID())
  }

  def "an organisation that has set nothing lets nobody connect, and no production writes"() {
    when:
      def policy = McpConfig.policyFrom([:])
    then:
      policy.access == McpAccessMode.NONE
      policy.maxSessionTtl == Duration.ofDays(1)
      policy.accessTokenTtl == Duration.ofMinutes(30)
      policy.clientPolicy == McpClientPolicy.ANY
      policy.allowedClients.isEmpty()
      policy.productionWrites == McpProductionWrites.DENY
      !policy.allowLocalAssistants
  }

  def "with the allowlist, assistants on the person's own computer connect only when local assistants are allowed"() {
    given: "a null identifier: the assistant receives access at a loopback or app address, so nothing is verified"
      def stored = ['mcp.client-policy': '"ALLOWLIST"', 'mcp.allowed-clients': '["claude.ai"]']
    expect:
      !McpConfig.policyFrom(stored).allowsClient(null)
      McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': 'true']).allowsClient(null)
    and: "it doesn't let in an https assistant that isn't listed"
      !McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': 'true']).allowsClient('chatgpt.com')
      McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': 'true']).allowsClient('claude.ai')
    and: "anything but a stored true is off"
      !McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': value]).allowLocalAssistants
    where:
      value << ['false', '"true"', 'not json', 'null']
  }

  def "stored values are read"() {
    when:
      def policy = McpConfig.policyFrom([
        'mcp.access': '"GROUPS"',
        'mcp.session.max-ttl': '"P7D"',
        'mcp.access-token.ttl': '"PT15M"',
        'mcp.client-policy': '"ALLOWLIST"',
        'mcp.allowed-clients': '["claude.ai", "https://chago.example/client.json"]',
        'mcp.production-writes': '"CONFIRM"',
      ])
    then:
      policy.access == McpAccessMode.GROUPS
      policy.maxSessionTtl == Duration.ofDays(7)
      policy.accessTokenTtl == Duration.ofMinutes(15)
      policy.clientPolicy == McpClientPolicy.ALLOWLIST
      policy.allowedClients == ['claude.ai', 'https://chago.example/client.json'] as Set
      policy.productionWrites == McpProductionWrites.CONFIRM
      policy.allowsClient('claude.ai')
      !policy.allowsClient('claude.ai.kwong.example')
      !policy.allowsClient(null)
  }

  def "values that can't be read fail closed"() {
    when:
      def policy = McpConfig.policyFrom([
        'mcp.access': '"EVERYONE-ish"',
        'mcp.session.max-ttl': '"P90D"',
        'mcp.client-policy': '"ANYTHING"',
        'mcp.allowed-clients': '"claude.ai"',
        'mcp.production-writes': 'not json',
      ])
    then:
      policy.access == McpAccessMode.NONE
      policy.maxSessionTtl == Duration.ofDays(30)
      policy.clientPolicy == McpClientPolicy.ALLOWLIST
      policy.allowedClients.isEmpty()
      policy.productionWrites == McpProductionWrites.DENY
  }

  def "a stored JSON null can't be read, so it fails closed as well, unlike a setting that was never stored"() {
    when:
      def policy = McpConfig.policyFrom([
        'mcp.access': 'null',
        'mcp.client-policy': 'null',
        'mcp.allowed-clients': 'null',
        'mcp.production-writes': 'null',
      ])
    then:
      policy.access == McpAccessMode.NONE
      policy.clientPolicy == McpClientPolicy.ALLOWLIST
      policy.allowedClients.isEmpty()
      policy.productionWrites == McpProductionWrites.DENY
    and: "a setting that was never stored, or was cleared, still takes its default"
      McpConfig.policyFrom(['mcp.client-policy': null]).clientPolicy == McpClientPolicy.ANY
  }

  def "settings are checked before they are saved"() {
    expect:
      (check(key, value) == null) == ok
    where:
      key                        | value                                 || ok
      'mcp.access'               | 'GROUPS'                              || true
      'mcp.allow-local-assistants' | true                                || true
      'mcp.allow-local-assistants' | false                               || true
      'mcp.allow-local-assistants' | 'true'                              || false
      'mcp.access'               | 'groups'                              || false
      'mcp.access'               | true                                  || false
      'mcp.session.max-ttl'      | 'P30D'                                || true
      'mcp.session.max-ttl'      | 'P31D'                                || false
      'mcp.session.max-ttl'      | 'PT1M'                                || false
      'mcp.session.max-ttl'      | 'a day'                               || false
      'mcp.access-token.ttl'     | 'PT5M'                                || true
      'mcp.access-token.ttl'     | 'PT25H'                               || false
      'mcp.client-policy'        | 'ALLOWLIST'                           || true
      'mcp.production-writes'    | 'ALLOW'                               || true
      'mcp.production-writes'    | 'YES'                                 || false
      'mcp.allowed-clients'      | ['claude.ai', 'chatgpt.com:8443']     || true
      'mcp.allowed-clients'      | ['https://kwong.example/client.json'] || true
      'mcp.allowed-clients'      | ['Claude']                            || false
      'mcp.allowed-clients'      | ['*.claude.ai']                       || false
      'mcp.allowed-clients'      | ['http://claude.ai/client.json']      || false
      'mcp.allowed-clients'      | ['https://claude.ai']                 || false
      'mcp.allowed-clients'      | ['https://ling@claude.ai/c.json']     || false
      'mcp.allowed-clients'      | 'claude.ai'                           || false
  }

  def "changing the session limit applies it to sessions already running"() {
    given:
      def api = Mock(McpSessionApi)
      def provider = Mock(IterableProvider)
      provider.iterator() >> { [api].iterator() }
      def cfg = new McpConfig(provider)
      def org = UUID.randomUUID()
      def policy = McpConfig.policyFrom(['mcp.session.max-ttl': '"PT2H"'])
    when:
      cfg.configUpdateCheck(['mcp.session.max-ttl': null], org)
    then:
      1 * api.forgetPolicy()
      1 * api.policy(org) >> policy
      1 * api.applyMaxSessionTtl(org, Duration.ofHours(2))
    when:
      cfg.configUpdateCheck(['mcp.access': null], org)
    then:
      1 * api.forgetPolicy()
      0 * api.applyMaxSessionTtl(_, _)
  }
}
