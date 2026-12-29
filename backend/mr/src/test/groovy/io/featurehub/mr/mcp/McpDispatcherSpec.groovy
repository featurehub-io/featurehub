package io.featurehub.mr.mcp

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.McpSkill
import io.featurehub.jersey.config.CacheJsonMapper
import spock.lang.Specification

class McpDispatcherSpec extends Specification {
  boolean writeCalled
  boolean skillCalled
  McpDispatcher dispatcher

  class Fake implements McpTool {
    String name
    String scope
    boolean readOnly
    McpSkill skill
    Closure<McpToolResult> body
    String title = 'fake'
    String description = 'a fake tool'
    Map<String, Object> inputSchema = [type: 'object']

    McpToolResult call(McpRequestContext context, JsonNode arguments) {
      return body.call(arguments)
    }
  }

  def setup() {
    def read = new Fake(name: 'list_tofu', scope: McpScopes.READ, readOnly: true,
      body: { JsonNode args -> McpToolResult.ok([kinds: ['silken', 'firm']]) })
    def write = new Fake(name: 'set_tofu', scope: McpScopes.FULL, readOnly: false,
      body: { JsonNode args -> writeCalled = true; McpToolResult.ok([done: true]) })
    def strict = new Fake(name: 'pick_tofu', scope: McpScopes.READ, readOnly: true,
      body: { JsonNode args -> throw new McpInvalidArgument('`kind` is required') })
    def skilled = new Fake(name: 'set_tofu_strategy', scope: McpScopes.FULL, readOnly: false,
      skill: McpSkill.STRATEGY_VALUES,
      body: { JsonNode args -> skillCalled = true; McpToolResult.ok([done: true]) })
    dispatcher = new McpDispatcher(new McpToolRegistry([read, write, strict, skilled]), '1.12.0')
  }

  JsonNode send(Map message, String scope = McpScopes.READ, Set<McpSkill> disabledSkills = [] as Set) {
    def outcome = dispatcher.dispatch(CacheJsonMapper.mapper.writeValueAsString(message),
      McpTestSupport.context(scope, [isSecure: { true }] as jakarta.ws.rs.core.SecurityContext,
        disabledSkills))
    return outcome instanceof McpDispatcher.Outcome.Reply ? outcome.body : null
  }

  def "initialize answers the version asked for when it is supported, else the newest"() {
    expect:
      send([jsonrpc: '2.0', id: 1, method: 'initialize', params: [protocolVersion: asked]])
        .at('/result/protocolVersion').asText() == answered
    where:
      asked        || answered
      '2025-06-18' || '2025-06-18'
      '2025-11-25' || '2025-11-25'
      '2024-11-05' || McpDispatcher.supportedVersions.first()
  }

  def "initialize says this server has tools and who it is"() {
    when:
      def result = send([jsonrpc: '2.0', id: 'chago', method: 'initialize', params: [:]]).get('result')
    then:
      result.at('/serverInfo/name').asText() == 'featurehub'
      result.at('/capabilities/tools/listChanged').asBoolean() == false
  }

  def "the instructions ask for the version whichever tool makes the change, as any of them may be switched off"() {
    when:
      def instructions = send([jsonrpc: '2.0', id: 'chago', method: 'initialize', params: [:]])
        .at('/result/instructions').asText()
    then:
      instructions.contains('pass the version you read to the tool that changes it')
      !instructions.contains('set_feature_value')
  }

  def "notifications and responses are accepted with nothing to send"() {
    expect:
      dispatcher.dispatch('{"jsonrpc":"2.0","method":"notifications/initialized"}', McpTestSupport.context('read'))
        instanceof McpDispatcher.Outcome.Accepted
      dispatcher.dispatch('{"jsonrpc":"2.0","id":4,"result":{}}', McpTestSupport.context('read'))
        instanceof McpDispatcher.Outcome.Accepted
  }

  def "a body with anything after its one message is not JSON-RPC, so nothing in it runs"() {
    when:
      def outcome = dispatcher.dispatch('{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"set_tofu"}} chago',
        McpTestSupport.context(McpScopes.FULL))
    then:
      outcome instanceof McpDispatcher.Outcome.Reply
      outcome.body.at('/error/code').asInt() == -32700
      !writeCalled
  }

  def "a request whose id is null is refused, not taken for a notification and dropped"() {
    when:
      def outcome = dispatcher.dispatch('{"jsonrpc":"2.0","id":null,"method":"tools/call","params":{"name":"set_tofu"}}',
        McpTestSupport.context(McpScopes.FULL))
    then:
      outcome instanceof McpDispatcher.Outcome.Reply
      outcome.body.at('/error/code').asInt() == -32600
      outcome.body.get('id').isNull()
      !writeCalled
  }

  def "arguments that aren't an object are invalid params, rather than taken as none"() {
    when:
      def body = send([jsonrpc: '2.0', id: 'juad', method: 'tools/call', params: [name: 'list_tofu', arguments: given]])
    then:
      body.at('/error/code').asInt() == -32602
      body.at('/error/message').asText().contains('arguments')
    where:
      given << [['silken'], 'firm', 3]
  }

  def "a batch, a body that isn't JSON, or a request with no method is refused"() {
    expect:
      (dispatcher.dispatch(body, McpTestSupport.context('read')) as McpDispatcher.Outcome.Reply).httpStatus == 400
    where:
      body << ['[{"jsonrpc":"2.0","id":1,"method":"ping"}]', 'kwong pastry', '{"jsonrpc":"2.0","id":1}',
               '{"jsonrpc":"1.0","id":1,"method":"ping"}']
  }

  def "an unknown method is a JSON-RPC error"() {
    expect:
      send([jsonrpc: '2.0', id: 1, method: 'resources/list']).at('/error/code').asInt() == McpDispatcher.METHOD_NOT_FOUND
  }

  def "tools/list shows a read session only the read tools, and a full session all of them"() {
    expect:
      send([jsonrpc: '2.0', id: 1, method: 'tools/list'], McpScopes.READ).at('/result/tools').collect { it.get('name').asText() } ==
        ['list_tofu', 'pick_tofu']
      send([jsonrpc: '2.0', id: 1, method: 'tools/list'], McpScopes.FULL).at('/result/tools').collect { it.get('name').asText() } ==
        ['list_tofu', 'set_tofu', 'pick_tofu', 'set_tofu_strategy']
  }

  def "a skill the organisation has switched off has its tools left out of tools/list, and the others stay"() {
    expect:
      send([jsonrpc: '2.0', id: 1, method: 'tools/list'], McpScopes.FULL, [McpSkill.STRATEGY_VALUES] as Set)
        .at('/result/tools').collect { it.get('name').asText() } == ['list_tofu', 'set_tofu', 'pick_tofu']
  }

  def "calling a switched-off skill's tool by name is refused as out of scope, and it doesn't run"() {
    when:
      def reply = send([jsonrpc: '2.0', id: 9, method: 'tools/call', params: [name: 'set_tofu_strategy', arguments: [:]]],
        McpScopes.FULL, [McpSkill.STRATEGY_VALUES] as Set)
    then:
      reply.at('/error/code').asInt() == McpDispatcher.OUT_OF_SCOPE
      reply.at('/error/data/skill').asText() == 'strategy-values'
      !skillCalled
    when: "with the skill on, the same call runs"
      reply = send([jsonrpc: '2.0', id: 9, method: 'tools/call', params: [name: 'set_tofu_strategy', arguments: [:]]],
        McpScopes.FULL)
    then:
      skillCalled
      reply.at('/result/isError').asBoolean() == false
  }

  def "a read session is still told it needs full access for a skill's write tool, not that the skill is off"() {
    when:
      def reply = send([jsonrpc: '2.0', id: 9, method: 'tools/call', params: [name: 'set_tofu_strategy', arguments: [:]]],
        McpScopes.READ, [McpSkill.STRATEGY_VALUES] as Set)
    then:
      reply.at('/error/data/requiredScope').asText() == 'full'
      !skillCalled
  }

  def "a read session calling a write tool by name gets an error and nothing runs"() {
    when:
      def reply = send([jsonrpc: '2.0', id: 9, method: 'tools/call', params: [name: 'set_tofu', arguments: [:]]], McpScopes.READ)
    then:
      reply.at('/error/code').asInt() == McpDispatcher.OUT_OF_SCOPE
      reply.at('/error/data/requiredScope').asText() == 'full'
      !writeCalled
  }

  def "a full session may call the write tool"() {
    when:
      def reply = send([jsonrpc: '2.0', id: 9, method: 'tools/call', params: [name: 'set_tofu', arguments: [:]]], McpScopes.FULL)
    then:
      writeCalled
      reply.at('/result/isError').asBoolean() == false
      reply.at('/result/structuredContent/done').asBoolean()
      CacheJsonMapper.mapper.readTree(reply.at('/result/content/0/text').asText()).get('done').asBoolean()
  }

  def "a tool's result is both text and structured content"() {
    when:
      def reply = send([jsonrpc: '2.0', id: 2, method: 'tools/call', params: [name: 'list_tofu']])
    then:
      reply.at('/result/structuredContent/kinds/0').asText() == 'silken'
  }

  def "bad arguments are a tool error the model can correct, and an unknown tool a protocol error"() {
    expect:
      send([jsonrpc: '2.0', id: 3, method: 'tools/call', params: [name: 'pick_tofu']]).at('/result/isError').asBoolean()
      send([jsonrpc: '2.0', id: 3, method: 'tools/call', params: [name: 'pick_tofu']]).at('/result/structuredContent/error').asText() ==
        '`kind` is required'
      send([jsonrpc: '2.0', id: 3, method: 'tools/call', params: [name: 'juad']]).at('/error/code').asInt() ==
        McpDispatcher.INVALID_PARAMS
  }

  def "every tool must declare a scope that matches whether it changes anything"() {
    when:
      new McpToolRegistry([new Fake(name: 'x_tool', scope: scope, readOnly: readOnly, body: {})])
    then:
      thrown(IllegalArgumentException)
    where:
      scope   | readOnly
      null    | true
      'admin' | true
      'full'  | true
      'read'  | false
  }

  def "the client family label comes from what was verified only"() {
    expect:
      McpMetrics.INSTANCE.clientFamily(new io.featurehub.db.api.McpClientInfo('x', name, identifier, 'h', verified)) == family
    where:
      name      | identifier                                 | verified || family
      'Claude'  | 'claude.ai'                                | true     || 'claude'
      'Claude'  | 'https://claude.ai/oauth/mcp-client'       | true     || 'claude'
      'ChatGPT' | 'chatgpt.com'                              | true     || 'chatgpt'
      'Claude'  | 'https://claude.ai/oauth/mcp-client'       | false    || 'unverified'
      'Claude'  | null                                       | true     || 'unverified'
      'Claude'  | 'claude.ai.kwong.example'                  | true     || 'other_verified'
      'Orm'     | 'https://ormkorn.example/client.json'      | true     || 'other_verified'
  }
}
