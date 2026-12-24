package io.featurehub.mr.mcp

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpScopes
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.api.ApplicationServiceDelegate
import io.featurehub.mr.api.EnvironmentFeatureServiceDelegate
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.api.FeatureHistoryServiceDelegate
import io.featurehub.mr.api.FeatureServiceDelegate
import io.featurehub.mr.api.PortfolioServiceDelegate
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RolloutStrategy
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * The write tools never undo someone else's change, never touch a lock, and respect the organisation's production
 * setting; the read tools never return a secret feature's value.
 */
class FeatureHubMcpToolsSpec extends Specification {
  PortfolioServiceDelegate portfolios = Mock()
  ApplicationServiceDelegate applications = Mock()
  EnvironmentServiceDelegate environments = Mock()
  FeatureServiceDelegate features = Mock()
  EnvironmentFeatureServiceDelegate values = Mock()
  FeatureHistoryServiceDelegate history = Mock()
  FeatureHubMcpTools tools
  SecurityContext security = Mock()
  UUID appId = UUID.randomUUID()
  UUID envId = UUID.randomUUID()

  def setup() {
    tools = new FeatureHubMcpTools(portfolios, applications, environments, features, values, history)
  }

  McpToolResult call(String tool, Object args, McpProductionWrites writes = McpProductionWrites.DENY, String scope = McpScopes.FULL) {
    // a JsonNode as it is (the mapper leaves out a null), anything else converted
    JsonNode node = args instanceof JsonNode ? args : CacheJsonMapper.mapper.valueToTree(args)
    def context = McpTestSupport.context(scope, writes, security)
    try {
      return tools.registry.find(tool).call(context, node)
    } catch (McpInvalidArgument e) {
      return McpToolResult.error(e.message, McpOutcome.INVALID)
    } catch (Exception e) {
      return McpToolErrors.INSTANCE.from(e, tool)
    }
  }

  Environment env(boolean production = false) {
    return new Environment().id(envId).applicationId(appId).name(production ? 'production' : 'uni').production(production)
  }

  Feature feature(FeatureValueType type = FeatureValueType.BOOLEAN, boolean secret = false) {
    return new Feature().id(UUID.randomUUID()).key('ALWAYS_WONDER').name('Always wonder').valueType(type).version(3)
      .secret(secret)
  }

  FeatureValue value(long version, boolean locked = false) {
    return new FeatureValue().id(UUID.randomUUID()).key('ALWAYS_WONDER').environmentId(envId).valueBoolean(false)
      .locked(locked).version(version)
      .rolloutStrategies([new RolloutStrategy().name('khon kaen').percentage(200000).value(true)])
  }

  def "a value is changed only from the version that was read, keeping its strategies and lock"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true])
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv ->
        fv.valueBoolean == true && fv.version == 7 && fv.locked == false && fv.rolloutStrategies*.name == ['khon kaen']
      }, security) >> value(8).valueBoolean(true)
      !result.isError
      result.structured.value.version == 8
  }

  def "a value read at an older version is not changed: the current state comes back instead"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(8)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.isError
      result.outcome == McpOutcome.CONFLICT
      result.structured.current.version == 8
  }

  def "a locked value can't be changed"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7, true)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.DENIED
  }

  def "production is refused unless the organisation allows it, and asking to confirm counts as refusing"() {
    given:
      environments.getEnvironment(envId, _, security) >> env(true)
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true],
        writes)
    then:
      (allowed ? 1 : 0) * values.updateFeatureForEnvironment(*_) >> value(8).valueBoolean(true)
      result.isError == !allowed
    where:
      writes                        || allowed
      McpProductionWrites.DENY      || false
      McpProductionWrites.CONFIRM   || false
      McpProductionWrites.ALLOW     || true
  }

  def "retiring in production counts as a production write"() {
    given:
      environments.getEnvironment(envId, _, security) >> env(true)
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, retired: true])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.DENIED
  }

  def "a value set for the first time uses version 0 and creates it"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> { throw new NotFoundException() }
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 0, value: 'keep silent'])
    then:
      1 * values.createFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv ->
        fv.valueString == 'keep silent' && fv.locked == false }, security) >> value(1).valueString('keep silent')
      !result.isError
  }

  def "a value of the wrong type is an error the model can correct, and nothing is written"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(type)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: v])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
    where:
      type                     | v
      FeatureValueType.BOOLEAN | 'true'
      FeatureValueType.NUMBER  | 'char-siu'
      FeatureValueType.STRING  | 4
      FeatureValueType.JSON    | '{not json'
  }

  def "a JSON value must be JSON all through, and nothing is written otherwise"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.JSON)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: v])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
    where:
      v << ['{"tofu":1} and then some', '', '   ']
  }

  def "a JSON null clears a JSON feature's value, rather than storing the text null"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.JSON)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueJson('{"juad":true}')
    when:
      def args = CacheJsonMapper.mapper.createObjectNode().put('environmentId', envId.toString())
        .put('key', 'ALWAYS_WONDER').put('version', 7).putNull('value')
      def result = call('set_feature_value', args)
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv -> fv.valueJson == null }, security) >>
        value(8)
      !result.isError
  }

  def "a feature's details changed by someone else between the check and the save is a conflict, with the current feature"() {
    given:
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >>> [feature(), feature().name('Fwend').version(4)]
      features.updateFeatureForApplication(*_) >> { throw new WebApplicationException(422) }
    when:
      def result = call('update_feature_details', [applicationId: appId.toString(), key: 'ALWAYS_WONDER', version: 3, name: 'Juad'])
    then:
      result.outcome == McpOutcome.CONFLICT
      result.structured.current.name == 'Fwend'
  }

  def "a feature's details that would duplicate another feature are an error to correct, not a conflict"() {
    given:
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      features.updateFeatureForApplication(*_) >> { throw new WebApplicationException(409) }
    when:
      def result = call('update_feature_details', [applicationId: appId.toString(), key: 'ALWAYS_WONDER', version: 3, name: 'Chago'])
    then:
      result.outcome == McpOutcome.INVALID
  }

  def "creating a feature whose key the application already has is an error to correct, not a conflict"() {
    given:
      features.createFeaturesForApplication(*_) >> { throw new WebApplicationException(409) }
    when:
      def result = call('create_feature', [applicationId: appId.toString(), key: 'KEEP_SILENT', name: 'Keep silent',
                                           type: 'BOOLEAN'])
    then:
      result.outcome == McpOutcome.INVALID
      result.structured.error.contains('already has a feature with key KEEP_SILENT')
  }

  def "a conflict from the server (someone changed it a moment ago) is reported as one"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
      values.updateFeatureForEnvironment(*_) >> { throw new WebApplicationException('Optimistic locking problem', 409) }
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true])
    then:
      result.outcome == McpOutcome.CONFLICT
  }

  def "a secret feature's value is never returned"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING, true)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >>
        value(7).valueString('kornaphat-api-key').rolloutStrategies([new RolloutStrategy().name('fiona').value('omu&co-key')])
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
      def text = CacheJsonMapper.mapper.writeValueAsString(result.structured)
    then:
      !text.contains('kornaphat-api-key')
      !text.contains('omu&co-key')
      result.structured.value.value == '(hidden: secret feature)'
  }

  def "a secret feature's value is hidden in every environment of get_feature"() {
    given:
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING, true)
      features.getAllFeatureValuesByApplicationForKey(appId, 'ALWAYS_WONDER', _, security) >> [
        new io.featurehub.mr.model.FeatureEnvironment().environment(env())
          .featureValue(value(7).valueString('kornaphat-api-key')
            .rolloutStrategies([new RolloutStrategy().name('fiona').value('omu&co-key')]))
      ]
    when:
      def result = call('get_feature', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
      def text = CacheJsonMapper.mapper.writeValueAsString(result.structured)
    then:
      !text.contains('kornaphat-api-key')
      !text.contains('omu&co-key')
      result.structured.environments[0].value.value == '(hidden: secret feature)'
  }

  def "a secret feature's value is hidden in its history"() {
    given:
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING, true)
      history.listFeatureHistory(appId, _, security) >> new io.featurehub.mr.model.FeatureHistoryList().items([
        new io.featurehub.mr.model.FeatureHistoryItem().envId(envId).history([
          new io.featurehub.mr.model.FeatureHistoryValue().version(2).value('kornaphat-api-key')
        ])
      ])
    when:
      def result = call('get_feature_history', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
      def text = CacheJsonMapper.mapper.writeValueAsString(result.structured)
    then:
      !text.contains('kornaphat-api-key')
      result.structured.items[0].changes[0].value == '(hidden: secret feature)'
  }

  def "a secret feature's value is hidden when it is set, and in the current state a conflict returns"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING, true)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('kornaphat-api-key')
      values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', _, security) >> { args -> args[2] }
    when: "it is set"
      def set = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: 'sirilak-api-key'])
    and: "it is set from an older version"
      def conflict = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 6, value: 'sirilak-api-key'])
    then:
      set.outcome == McpOutcome.OK
      conflict.outcome == McpOutcome.CONFLICT
      [set, conflict].every { r ->
        def text = CacheJsonMapper.mapper.writeValueAsString(r.structured)
        !text.contains('kornaphat-api-key') && !text.contains('sirilak-api-key')
      }
      set.structured.value.value == '(hidden: secret feature)'
      conflict.structured.current.value == '(hidden: secret feature)'
  }

  def "get_feature leaves out the environment's description, which it isn't given, rather than saying there is none"() {
    given:
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      features.getAllFeatureValuesByApplicationForKey(appId, 'ALWAYS_WONDER', _, security) >> [
        new io.featurehub.mr.model.FeatureEnvironment().environment(env()).featureValue(value(7))
      ]
    when:
      def result = call('get_feature', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
    then:
      result.structured.environments[0].environment.name == 'uni'
      !result.structured.environments[0].environment.containsKey('description')
  }

  def "a value someone else changed between the check and the save, so ours wasn't applied, is a conflict and not a success"() {
    given: "it is 'ling' at version 7 when read, and someone changes it to 'orm' before the save"
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('ling')
      values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', _, security) >> value(8).valueString('orm')
    when: "the model asks for 'ling' from version 7, which the merge sees as no change"
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: 'ling'])
    then:
      result.outcome == McpOutcome.CONFLICT
      result.structured.current.value == 'orm'
      result.structured.current.version == 8
  }

  def "retiring only, while someone else changes the value, is saved and is not a conflict"() {
    given: "it is 'ling' at version 7 when read, and someone changes it to 'orm' before the retirement is saved"
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('ling')
    when: "the model asks only to retire it"
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, retired: true])
    then: "the save asks for the retirement, from the version and value that were read"
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv ->
        fv.retired == true && fv.version == 7 && fv.valueString == 'ling'
      }, security) >> value(8).valueString('orm').retired(true)
      result.outcome == McpOutcome.OK
      result.structured.value.retired == true
      result.structured.value.value == 'orm'
  }

  def "a value that lost to someone else's change while the retirement was saved says the retirement was saved"() {
    given: "it is 'ling' at version 7 when read, and someone changes it to 'orm' before the save"
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('ling')
      values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', _, security) >> value(8).valueString('orm').retired(true)
    when: "the model asks for 'ling' and to retire it"
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: 'ling',
                                              retired: true])
    then: "it is a conflict, which doesn't claim nothing changed: the retirement was saved and the value wasn't"
      result.outcome == McpOutcome.CONFLICT
      result.structured.error.contains('retired')
      result.structured.error.contains('was saved')
      result.structured.current.value == 'orm'
      result.structured.current.retired == true
  }

  def "get_feature_value reads the feature after the value, so a value made secret meanwhile is still hidden"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
    then:
      1 * values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('kornaphat-api-key')
    then:
      1 * features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING, true)
      result.structured.value.value == '(hidden: secret feature)'
  }

  def "get_feature reads the feature after its values"() {
    when:
      call('get_feature', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
    then:
      1 * features.getAllFeatureValuesByApplicationForKey(appId, 'ALWAYS_WONDER', _, security) >> []
    then:
      1 * features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
  }

  def "get_feature_history reads the feature after the history"() {
    when:
      call('get_feature_history', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
    then:
      1 * history.listFeatureHistory(appId, _, security) >> new io.featurehub.mr.model.FeatureHistoryList().items([])
    then:
      1 * features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
  }

  def "a value's application and portfolio shared strategies are returned, with a secret feature's values hidden"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING, secret)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('chago')
        .rolloutStrategyInstances([new io.featurehub.mr.model.RolloutStrategyInstance().name('juad').value('tofu')])
        .portfolioStrategyInstances([new io.featurehub.mr.model.RolloutStrategyInstance().name('fwend').value('uni').disabled(true)])
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
      def shared = result.structured.value.sharedStrategies
    then:
      shared*.name == ['juad', 'fwend']
      shared*.from == ['application', 'portfolio']
      shared*.disabled == [false, true]
      shared*.value == expected
    where:
      secret | expected
      false  | ['tofu', 'uni']
      true   | ['(hidden: secret feature)', '(hidden: secret feature)']
  }

  def "an argument a tool doesn't take is refused, so a misspelt one isn't silently ignored"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true,
                                              retire: true])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
      result.structured.error.contains('`retire`')
      result.structured.error.contains('`retired`')
  }

  def "create_feature says creating a feature isn't covered by the production setting"() {
    expect:
      tools.registry.find('create_feature').description.contains("isn't covered by the organisation's production setting")
  }

  def "an environment's description is returned, so it is asked for"() {
    given:
      environments.findEnvironments(appId, { it.includeDetails == true }, security) >>
        [env().description('where the isaan team tries things')]
    when:
      def result = call('list_environments', [applicationId: appId.toString()], McpProductionWrites.DENY, McpScopes.READ)
    then:
      result.structured.items[0].description == 'where the isaan team tries things'
  }

  def "an environment read for a value has its description too"() {
    given:
      environments.getEnvironment(envId, { it.includeDetails == true }, security) >>
        env().description('where the isaan team tries things')
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpProductionWrites.DENY, McpScopes.READ)
    then:
      result.structured.environment.description == 'where the isaan team tries things'
  }

  def "a new boolean feature says it starts false and locked everywhere, and a new feature of another type that it has no value"() {
    given:
      features.createFeaturesForApplication(appId, _, _, security) >> { args ->
        [new Feature().id(UUID.randomUUID()).key(args[1].key).name(args[1].name).valueType(args[1].valueType).version(1)] }
    when:
      def flag = call('create_feature', [applicationId: appId.toString(), key: 'CHAR_SIU', name: 'Char siu', type: 'BOOLEAN'])
      def text = call('create_feature', [applicationId: appId.toString(), key: 'TOFU', name: 'Tofu', type: 'STRING'])
    then:
      flag.structured.note.contains('false and locked in every environment')
      flag.structured.note.contains('unlock')
      text.structured.note.contains('no value in any environment')
      tools.registry.find('create_feature').description.contains('boolean')
      tools.registry.find('create_feature').description.contains('locked')
  }

  def "a feature's details change only from the version read, and only its name and description"() {
    given:
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
    when:
      def stale = call('update_feature_details', [applicationId: appId.toString(), key: 'ALWAYS_WONDER', version: 2, name: 'Juad'])
    then:
      0 * features.updateFeatureForApplication(*_)
      stale.outcome == McpOutcome.CONFLICT
    when:
      def ok = call('update_feature_details', [applicationId: appId.toString(), key: 'ALWAYS_WONDER', version: 3, name: 'Juad'])
    then:
      1 * features.updateFeatureForApplication(appId, 'ALWAYS_WONDER', { Feature f ->
        f.name == 'Juad' && f.key == 'ALWAYS_WONDER' && f.valueType == FeatureValueType.BOOLEAN && f.version == 3 }, _, security) >>
        [feature().name('Juad').version(4)]
      ok.structured.feature.name == 'Juad'
  }

  def "a refusal by the admin API is a tool error saying so"() {
    given:
      environments.getEnvironment(envId, _, security) >> { throw new ForbiddenException() }
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'])
    then:
      result.outcome == McpOutcome.DENIED
  }

  def "lists are capped"() {
    given:
      features.getAllFeaturesForApplication(appId, _, security) >> (1..300).collect {
        new Feature().key("TOFU_$it").name("tofu $it").valueType(FeatureValueType.BOOLEAN)
      }
    when:
      def result = call('list_features', [applicationId: appId.toString(), limit: 10])
    then:
      result.structured.items.size() == 10
      result.structured.total == 300
      result.structured.truncated
  }

  def "every tool that changes something needs full, and the catalogue has no delete"() {
    expect:
      tools.registry.tools.findAll { !it.readOnly }*.name.sort() == ['create_feature', 'set_feature_value', 'update_feature_details']
      tools.registry.tools.every { it.readOnly == (it.scope == McpScopes.READ) }
      tools.registry.tools.every { !it.name.contains('delete') }
  }

  def "the new value replaces the generic value the server reads first, not just the typed one"() {
    given: "what was read carries its value in both forms, as the admin API returns it"
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(type)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).value(old)
    when:
      call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: sent])
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv -> fv.value == expected }, security) >> value(8)
    where:
      type                     | old                 | sent              || expected
      FeatureValueType.BOOLEAN | false               | true              || true
      FeatureValueType.NUMBER  | 1                   | 12.5              || new BigDecimal('12.5')
      FeatureValueType.STRING  | 'chago'             | 'fiona'           || 'fiona'
      FeatureValueType.JSON    | '{"tofu":1}'        | [uni: 'juad']     || '{"uni":"juad"}'
  }
}
