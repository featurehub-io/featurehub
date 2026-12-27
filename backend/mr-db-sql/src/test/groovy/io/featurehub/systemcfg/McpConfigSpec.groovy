package io.featurehub.systemcfg

import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpClientPolicy
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpSessionApi
import io.featurehub.db.api.McpSkill
import io.featurehub.mr.model.UpdatedSystemConfig
import org.glassfish.hk2.api.IterableProvider
import spock.lang.Specification

import java.time.Duration

class McpConfigSpec extends Specification {
  McpConfig config = new McpConfig(Mock(IterableProvider))

  String check(String key, Object value) {
    return config.presaveUpdateCheck([new UpdatedSystemConfig().key(key).value(value)], UUID.randomUUID())
  }

  /** a client verified as [identifier] (null for nothing) that receives its code at [redirectHost] */
  static McpClientInfo client(String identifier, String redirectHost = identifier ?: '127.0.0.1') {
    new McpClientInfo('fhc_ling', 'Ling', identifier, redirectHost, identifier != null)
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
      policy.trustedAppSchemes.isEmpty()
    and: "every skill is on until it is switched off"
      policy.disabledSkills.isEmpty()
      McpSkill.values().every { policy.allowsSkill(it) }
  }

  def "a skill is off only when it is stored as false, or as something that can't be read"() {
    expect:
      McpConfig.policyFrom(stored).allowsSkill(McpSkill.STRATEGY_VALUES) == on
    where:
      stored                                      || on
      [:]                                         || true
      ['mcp.skills.strategy-values': null]        || true
      ['mcp.skills.strategy-values': 'true']      || true
      ['mcp.skills.strategy-values': 'false']     || false
      ['mcp.skills.strategy-values': 'null']      || false
      ['mcp.skills.strategy-values': '"true"']    || false
      ['mcp.skills.strategy-values': 'not json']  || false
  }

  def "each skill is switched off by itself, leaving the others on"() {
    expect:
      McpConfig.policyFrom([(McpConfig.skillKey(skill)): 'false']).disabledSkills == [skill] as Set
    where:
      skill << McpSkill.values().toList()
  }

  def "a tool in no skill is always allowed, even with every skill switched off"() {
    expect:
      McpConfig.policyFrom(['mcp.skills.strategy-values': 'false']).allowsSkill(null)
  }

  def "each skill is a setting of its own, on by default, so the admin app can list it"() {
    expect:
      McpSkill.values().every { skill ->
        def known = config.knownConfig.find { it.key == McpConfig.skillKey(skill) }
        known != null && known.defaultValue == true && known.description.length() > 0
      }
      McpSkill.values().collect { McpConfig.skillKey(it) } == ['mcp.skills.feature-values', 'mcp.skills.strategy-values',
        'mcp.skills.retire-features', 'mcp.skills.create-features', 'mcp.skills.feature-details']
  }

  def "with the allowlist, assistants on the person's own computer connect only when local assistants are allowed"() {
    given: "a null identifier: the assistant receives access at a loopback or app address, so nothing is verified"
      def stored = ['mcp.client-policy': '"ALLOWLIST"', 'mcp.allowed-clients': '["claude.ai"]']
    expect:
      !McpConfig.policyFrom(stored).allowsClient(client(null))
      McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': 'true']).allowsClient(client(null))
    and: "it doesn't let in an https assistant that isn't listed"
      !McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': 'true']).allowsClient(client('chatgpt.com'))
      McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': 'true']).allowsClient(client('claude.ai'))
    and: "anything but a stored true is off"
      !McpConfig.policyFrom(stored + ['mcp.allow-local-assistants': value]).allowLocalAssistants
    where:
      value << ['false', '"true"', 'not json', 'null']
  }

  def "local assistants are only those receiving access on the person's own computer, not an https IP address elsewhere"() {
    given:
      def policy = McpConfig.policyFrom(['mcp.client-policy': '"ALLOWLIST"', 'mcp.allowed-clients': '["claude.ai"]',
                                         'mcp.allow-local-assistants': 'true'])
    expect: "nothing is verified for any of these"
      policy.allowsClient(client(null, redirectHost)) == allowed
    and: "with ANY, all of them may connect"
      McpConfig.policyFrom(['mcp.client-policy': '"ANY"']).allowsClient(client(null, redirectHost))
    where:
      redirectHost              || allowed
      '127.0.0.1'               || true    // http://127.0.0.1:4000/cb
      '[::1]'                   || true
      'localhost'               || true
      'kornaphat.localhost'     || true
      // an app's link is never this computer: only a trusted scheme lets it in
      'cursor://anysphere.cursor-mcp' || false // cursor://anysphere.cursor-mcp/oauth/cb
      'vscode:'                 || false   // an app scheme with no host, vscode:/callback
      'x-safari-https://chago.example' || false
      '93.184.216.34'           || false   // https://93.184.216.34/cb: a server somewhere
      '0x5db8d822'              || false   // the same, as a browser reads hex
      '[2606:4700::1111]'       || false
      '10.0.0.5'                || false
  }

  def "with the allowlist, an app's link connects only when its scheme is trusted, whether or not local assistants are"() {
    given:
      def stored = ['mcp.client-policy': '"ALLOWLIST"', 'mcp.allowed-clients': '["claude.ai"]',
                    'mcp.allow-local-assistants': 'true']
    expect:
      McpConfig.policyFrom(stored + ['mcp.trusted-app-schemes': trusted]).allowsClient(client(null, redirectHost)) == allowed
    where:
      trusted                  | redirectHost                       || allowed
      '["cursor", "vscode"]'   | 'cursor://anysphere.cursor-mcp'    || true
      '["cursor", "vscode"]'   | 'vscode:'                          || true
      '["cursor", "vscode"]'   | 'x-safari-https://chago.example'   || false
      '["cursor", "vscode"]'   | 'googlechromes://chago.example'    || false
      '["vscode"]'             | 'cursor://anysphere.cursor-mcp'    || false
      // what can't be read trusts nothing; an entry that isn't a scheme is left out
      '"cursor"'               | 'cursor://anysphere.cursor-mcp'    || false
      'not json'               | 'cursor://anysphere.cursor-mcp'    || false
      'null'                   | 'cursor://anysphere.cursor-mcp'    || false
      '["Cursor:", "vscode"]'  | 'cursor://anysphere.cursor-mcp'    || false
      '["Cursor:", "vscode"]'  | 'vscode:'                          || true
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
      policy.allowsClient(client('claude.ai'))
      !policy.allowsClient(client('claude.ai.kwong.example'))
      !policy.allowsClient(client(null))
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
      'mcp.trusted-app-schemes'  | ['cursor', 'vscode', 'com.kwong.app'] || true
      'mcp.trusted-app-schemes'  | []                                    || true
      'mcp.trusted-app-schemes'  | ['Cursor']                            || false
      'mcp.trusted-app-schemes'  | ['cursor:']                           || false
      'mcp.trusted-app-schemes'  | ['cursor://']                         || false
      'mcp.trusted-app-schemes'  | ['https']                             || false
      'mcp.trusted-app-schemes'  | ['http']                              || false
      'mcp.trusted-app-schemes'  | ['javascript']                        || false
      'mcp.trusted-app-schemes'  | ['1password']                         || false
      'mcp.trusted-app-schemes'  | 'cursor'                              || false
      'mcp.trusted-app-schemes'  | ['k' + 'w' * 63]                      || true
      'mcp.trusted-app-schemes'  | ['k' + 'w' * 64]                      || false
      'mcp.trusted-app-schemes'  | ['a' * 255]                           || false
      'mcp.skills.strategy-values' | false                               || true
      'mcp.skills.strategy-values' | true                                || true
      'mcp.skills.strategy-values' | 'false'                             || false
      'mcp.skills.strategy-values' | ['false']                           || false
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

  def "switching a skill off forgets the policy every session reads, as any other MCP setting does"() {
    given:
      def api = Mock(McpSessionApi)
      def provider = Mock(IterableProvider)
      provider.iterator() >> { [api].iterator() }
    when:
      new McpConfig(provider).configUpdateCheck(['mcp.skills.strategy-values': null], UUID.randomUUID())
    then:
      1 * api.forgetPolicy()
  }
}
