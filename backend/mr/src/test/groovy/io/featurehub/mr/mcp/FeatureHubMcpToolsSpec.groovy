package io.featurehub.mr.mcp

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.mr.model.EnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPermission
import io.featurehub.mr.model.ApplicationPermissions
import io.featurehub.mr.model.FeatureEnvironment
import io.featurehub.mr.model.FeatureHistoryItem
import io.featurehub.mr.model.FeatureHistoryList
import io.featurehub.mr.model.FeatureHistoryValue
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
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import io.featurehub.mr.model.RolloutStrategyFieldType
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.db.api.McpSkill
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * The write tools never undo someone else's change, never touch a lock, and respect whether the environment's
 * policy lets AI assistants make changes. A feature marked secret gets no special handling.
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

  McpToolResult call(String tool, Object args, String scope = McpScopes.FULL) {
    // a JsonNode as it is (the mapper leaves out a null), anything else converted
    JsonNode node = args instanceof JsonNode ? args : CacheJsonMapper.mapper.valueToTree(args)
    def context = McpTestSupport.context(scope, security)
    try {
      return tools.registry.find(tool).call(context, node)
    } catch (McpInvalidArgument e) {
      return McpToolResult.error(e.message, McpOutcome.INVALID)
    } catch (Exception e) {
      return McpToolErrors.INSTANCE.from(e, tool)
    }
  }

  Environment env() {
    return new Environment().id(envId).applicationId(appId).name('uni').production(false)
  }

  /** an environment AI assistants can't make changes in, as the production policy starts */
  Environment closed(UUID id = envId, String name = 'production') {
    return new Environment().id(id).applicationId(appId).name(name).production(true)
      .policy(new EnvironmentPolicy().name('production').aiChanges(false).legacyProduction(true))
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

  def "whether an assistant can make changes in an environment is its policy's choice, and it can always read: #why"() {
    given:
      environments.getEnvironment(envId, _, security) >> env().production(production)
        .policy(has ? new EnvironmentPolicy().name('kwong').aiChanges(aiChanges).legacyProduction(legacy) : null)
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def read = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
      def written = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true])
    then:
      (allowed ? 1 : 0) * values.updateFeatureForEnvironment(*_) >> value(8).valueBoolean(true)
      written.outcome == (allowed ? McpOutcome.OK : McpOutcome.DENIED)
      read.outcome == McpOutcome.OK
      read.structured.value.value == false
      read.structured.environment.aiChanges == allowed
    where:
      why                                                  | has   | aiChanges | legacy | production || allowed
      "no policy"                                          | false | null      | null   | false      || true
      "a policy that allows it"                            | true  | true      | false  | false      || true
      "a policy that doesn't"                              | true  | false     | false  | false      || false
      "a production one that allows it"                    | true  | true      | true   | true       || true
      "a production one that doesn't"                      | true  | false     | true   | true       || false
      "marked production, still waiting for its policy"    | false | null      | null   | true       || false
      "marked production, with a policy that isn't one"    | true  | true      | false  | true       || false
  }

  def "#tool is refused, and changes nothing, where the environment's policy doesn't let AI assistants make changes"() {
    given:
      environments.getEnvironment(envId, _, security) >> closed()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7)
    when:
      def result = call(tool, [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7] + args)
    then:
      0 * values.updateFeatureForEnvironment(*_)
      0 * values.createFeatureForEnvironment(*_)
      result.outcome == McpOutcome.DENIED
      result.structured.error.contains('production')
      result.structured.error.contains('policy')
    where:
      tool                 | args
      'set_feature_value'  | [value: true]
      'retire_feature'     | [retired: true]
      'retire_feature'     | [retired: false]
      'set_strategy_value' | [strategy: 'isaan', value: false]
  }

  def "a policy that doesn't let AI assistants make changes doesn't stop them reading a feature everywhere, or its history"() {
    given:
      environments.findEnvironments(appId, _, security) >> [closed()]
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING)
      features.getAllFeatureValuesByApplicationForKey(appId, 'ALWAYS_WONDER', _, security) >> [
        new FeatureEnvironment().environment(closed()).featureValue(value(7).valueString('keep silent'))]
      history.listFeatureHistory(appId, _, security) >> new FeatureHistoryList().items([
        new FeatureHistoryItem().envId(envId).history([new FeatureHistoryValue().version(2).value('chago')])])
    when:
      def everywhere = call('get_feature', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
      def past = call('get_feature_history', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
    then:
      everywhere.structured.environments[0].value.value == 'keep silent'
      !everywhere.structured.environments[0].environment.aiChanges
      past.structured.items[0].changes[0].value == 'chago'
  }

  def "every environment is listed, with whether AI assistants can make changes there, and so are the person's permissions"() {
    given:
      def closedId = UUID.randomUUID()
      environments.findEnvironments(appId, _, security) >> [env(), closed(closedId)]
      applications.applicationPermissions(appId, security) >> new ApplicationPermissions().applicationRoles([])
        .environments([new EnvironmentPermission().id(envId).name('uni').roles([]),
                       new EnvironmentPermission().id(closedId).name('production').roles([])])
    when:
      def listed = call('list_environments', [applicationId: appId.toString()], McpScopes.READ)
      def mine = call('get_my_permissions', [applicationId: appId.toString()], McpScopes.READ)
    then:
      listed.structured.items.collectEntries { [it.name, it.aiChanges] } == [uni: true, production: false]
      mine.structured.environments.collectEntries { [it.name, it.aiChanges] } == [uni: true, production: false]
      mine.structured.connection == [scope: McpScopes.READ]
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

  def "get_feature leaves out the environment's description, which it isn't given, rather than saying there is none"() {
    given:
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      features.getAllFeatureValuesByApplicationForKey(appId, 'ALWAYS_WONDER', _, security) >> [
        new io.featurehub.mr.model.FeatureEnvironment().environment(env()).featureValue(value(7))
      ]
    when:
      def result = call('get_feature', [applicationId: appId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
    then:
      result.structured.environments[0].environment.name == 'uni'
      !result.structured.environments[0].environment.containsKey('description')
  }

  def "retire_feature says it is saved even if the value changed while it was saved, keeping that value"() {
    expect:
      tools.registry.find('retire_feature').description.contains('this still succeeds')
      tools.registry.find('retire_feature').description.contains('their value is kept')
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
      def result = call('retire_feature', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, retired: true])
    then: "the save asks for the retirement, from the version and value that were read"
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv ->
        fv.retired == true && fv.version == 7 && fv.valueString == 'ling'
      }, security) >> value(8).valueString('orm').retired(true)
      result.outcome == McpOutcome.OK
      result.structured.value.retired == true
      result.structured.value.value == 'orm'
  }

  def "retiring that someone else's change beat while it was saved is a conflict, not a success"() {
    given: "it is brought back, or retired, by someone else before the save"
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).retired(retired)
      values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', _, security) >> value(8).retired(!retired)
    when:
      def result = call('retire_feature', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, retired: retired])
    then:
      result.outcome == McpOutcome.CONFLICT
      result.structured.current.retired == !retired
    where:
      retired << [true, false]
  }

  def "a retired feature is brought back, and its value and strategies are sent as they were read"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).retired(true)
    when:
      def result = call('retire_feature', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, retired: false])
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv ->
        fv.retired == false && fv.valueBoolean == false && fv.rolloutStrategies*.name == ['khon kaen']
      }, security) >> value(8).retired(false)
      result.outcome == McpOutcome.OK
  }

  def "a feature whose value is locked, or was read at an older version, can't be retired"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7, locked)
    when:
      def result = call('retire_feature', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: version, retired: true])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == outcome
    where:
      locked | version || outcome
      true   | 7       || McpOutcome.DENIED
      false  | 6       || McpOutcome.CONFLICT
  }

  def "setting a value can't retire a feature, nor retiring one set its value, as an organisation can switch each off"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call(tool, [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7] + args)
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
      result.structured.error.contains(says)
    where:
      tool                | args                         || says
      'set_feature_value' | [value: true, retired: true] || "doesn't take `retired`"
      'set_feature_value' | [:]                          || '`value` is required'
      'retire_feature'    | [value: true, retired: true] || "doesn't take `value`"
      'retire_feature'    | [:]                          || '`retired` is required'
  }

  def "a value's application and portfolio shared strategies are returned"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('chago')
        .rolloutStrategyInstances([new io.featurehub.mr.model.RolloutStrategyInstance().name('juad').value('tofu')])
        .portfolioStrategyInstances([new io.featurehub.mr.model.RolloutStrategyInstance().name('fwend').value('uni').disabled(true)])
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
      def shared = result.structured.value.sharedStrategies
    then:
      shared*.name == ['juad', 'fwend']
      shared*.from == ['application', 'portfolio']
      shared*.disabled == [false, true]
      shared*.value == ['tofu', 'uni']
  }

  def "a feature marked secret gets no special handling: its value is returned like any other"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.STRING, true)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7).valueString('kornaphat')
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
    then:
      result.structured.value.value == 'kornaphat'
      tools.registry.find('get_feature_value').description.contains('marked secret is returned like any other')
  }

  def "an argument a tool doesn't take is refused, so a misspelt one isn't silently ignored"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> value(7)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER', version: 7, value: true,
                                              vlaue: false])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
      result.structured.error.contains('`vlaue`')
      result.structured.error.contains('`value`')
  }

  def "create_feature says a creator sets starting values everywhere, even where a policy stops AI assistants making changes"() {
    expect:
      tools.registry.find('create_feature').description.contains("including ones they have no access to")
      tools.registry.find('create_feature').description.contains("whose policy doesn't let AI assistants make changes")
  }

  def "an environment's description is returned, so it is asked for"() {
    given:
      environments.findEnvironments(appId, { it.includeDetails == true }, security) >>
        [env().description('where the isaan team tries things')]
    when:
      def result = call('list_environments', [applicationId: appId.toString()], McpScopes.READ)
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
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
    then:
      result.structured.environment.description == 'where the isaan team tries things'
  }

  def "a new boolean feature says it starts false, one of another type that it has no value, and both that a policy can lock them"() {
    given:
      features.createFeaturesForApplication(appId, _, _, security) >> { args ->
        [new Feature().id(UUID.randomUUID()).key(args[1].key).name(args[1].name).valueType(args[1].valueType).version(1)] }
    when:
      def flag = call('create_feature', [applicationId: appId.toString(), key: 'CHAR_SIU', name: 'Char siu', type: 'BOOLEAN'])
      def text = call('create_feature', [applicationId: appId.toString(), key: 'TOFU', name: 'Tofu', type: 'STRING'])
    then:
      flag.structured.note.contains('false in every environment')
      [flag, text].every { it.structured.note.contains('policy starts new values locked') && it.structured.note.contains('unlock') }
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
      tools.registry.tools.findAll { !it.readOnly }*.name.sort() ==
        ['create_feature', 'retire_feature', 'set_feature_value', 'set_strategy_value', 'update_feature_details']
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

  UUID juadId = UUID.randomUUID()
  UUID fwendId = UUID.randomUUID()

  /** a value with a strategy of its own, an application strategy and a portfolio strategy */
  FeatureValue strategised(long version, boolean locked = false) {
    return new FeatureValue().id(UUID.randomUUID()).key('ALWAYS_WONDER').environmentId(envId).valueBoolean(false)
      .locked(locked).retired(false).version(version)
      .rolloutStrategies([
        new RolloutStrategy().id('kk01').name('khon kaen').percentage(200000).value(false)
          .attributes([new RolloutStrategyAttribute().id('at01').fieldName('country')
            .conditional(RolloutStrategyAttributeConditional.EQUALS).type(RolloutStrategyFieldType.STRING)
            .values(['thailand'])]),
        new RolloutStrategy().id('is02').name('isaan').value(true),
      ])
      .rolloutStrategyInstances([new RolloutStrategyInstance().strategyId(juadId).name('juad').value(true).percentageOverride(5000)])
      .portfolioStrategyInstances([new RolloutStrategyInstance().strategyId(fwendId).name('fwend').value(false).disabled(true)])
  }

  McpToolResult setStrategy(Map args) {
    return call('set_strategy_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'] + args)
  }

  /** what the update asked to change: nothing but [changed] may differ from what was read */
  static boolean onlyChanged(FeatureValue sent, FeatureValue read, Closure<Void> change) {
    def expected = CacheJsonMapper.mapper.convertValue(read, FeatureValue)
    change(expected)
    return CacheJsonMapper.mapper.valueToTree(sent) == CacheJsonMapper.mapper.valueToTree(expected)
  }

  def "a strategy of the value's own serves the new value, and nothing else on the value changes"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      def read = strategised(7)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> read
      FeatureValue sent = null
    when:
      def result = setStrategy([version: 7, strategy: 'khon kaen', value: true])
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', _, security) >> { args ->
        sent = args[2]
        return strategised(8).tap { rolloutStrategies[0].value = true }
      }
      onlyChanged(sent, read) { FeatureValue fv -> fv.rolloutStrategies[0].value = true }
      !result.isError
      result.structured.strategy == [id: 'kk01', name: 'khon kaen', from: 'feature value']
      result.structured.value.version == 8
  }

  def "an application strategy linked to the value is chosen by name, keeping its percentage override"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      def read = strategised(7)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> read
      FeatureValue sent = null
    when:
      def result = setStrategy([version: 7, strategy: 'Juad', value: false])
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', _, security) >> { args ->
        sent = args[2]
        // shared strategies' values come back as text
        return strategised(8).tap { rolloutStrategyInstances[0].value = 'false' }
      }
      onlyChanged(sent, read) { FeatureValue fv -> fv.rolloutStrategyInstances[0].value = false }
      sent.rolloutStrategyInstances[0].percentageOverride == 5000
      !result.isError
      result.structured.strategy.from == 'application'
  }

  def "a portfolio strategy linked to the value is chosen by id, and stays disabled"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      def read = strategised(7)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> read
      FeatureValue sent = null
    when:
      def result = setStrategy([version: 7, strategy: fwendId.toString(), value: true])
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', _, security) >> { args ->
        sent = args[2]
        return strategised(8).tap { portfolioStrategyInstances[0].value = 'true' }
      }
      onlyChanged(sent, read) { FeatureValue fv -> fv.portfolioStrategyInstances[0].value = true }
      sent.portfolioStrategyInstances[0].disabled
      !result.isError
      result.structured.strategy == [id: fwendId.toString(), name: 'fwend', from: 'portfolio']
  }

  def "a strategy the value doesn't have is refused with the ones it has, and nothing is saved"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7)
    when:
      def result = setStrategy([version: 7, strategy: 'kohn kaen pastry', value: true])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
      result.structured.strategies*.name == ['khon kaen', 'isaan', 'juad', 'fwend']
      result.structured.strategies*.from == ['feature value', 'feature value', 'application', 'portfolio']
  }

  def "a name more than one strategy has is refused with the list, so one can be picked by id"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7).tap {
        portfolioStrategyInstances[0].name = 'Khon Kaen'
      }
    when:
      def byName = setStrategy([version: 7, strategy: 'khon kaen', value: true])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      byName.outcome == McpOutcome.INVALID
      byName.structured.error.contains('give its id')
      byName.structured.strategies*.id == ['kk01', 'is02', juadId.toString(), fwendId.toString()]
  }

  def "a strategy value of the wrong type is refused, and nothing is saved"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(type)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7)
    when:
      def result = setStrategy([version: 7, strategy: 'isaan', value: value])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
    where:
      type                      | value
      FeatureValueType.BOOLEAN  | 'true'
      FeatureValueType.BOOLEAN  | null
      FeatureValueType.NUMBER   | 'twelve'
      FeatureValueType.STRING   | 12
      FeatureValueType.JSON     | '{"uni": '
  }

  def "a number strategy's value is stored as the number, and one saved as text of the same number is what was asked for"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature(FeatureValueType.NUMBER)
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7)
    when:
      def result = setStrategy([version: 7, strategy: 'juad', value: 12.5])
    then:
      1 * values.updateFeatureForEnvironment(envId, 'ALWAYS_WONDER', { FeatureValue fv ->
        fv.rolloutStrategyInstances[0].value == new BigDecimal('12.5') }, security) >>
        strategised(8).tap { rolloutStrategyInstances[0].value = '12.50' }
      !result.isError
  }

  def "a locked value's strategies can't be changed"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7, true)
    when:
      def result = setStrategy([version: 7, strategy: 'isaan', value: false])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.DENIED
  }

  def "a strategy value read at an older version is a conflict with the current state, and nothing is saved"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(8)
    when:
      def result = setStrategy([version: 7, strategy: 'isaan', value: false])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.CONFLICT
      result.structured.current.version == 8
  }

  def "a strategy value someone else's change beat while it was saved is a conflict, not a success"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7)
    when:
      def result = setStrategy([version: 7, strategy: 'isaan', value: false])
    then: "the merge kept their value, so the strategy still serves true"
      1 * values.updateFeatureForEnvironment(*_) >> strategised(9)
      result.outcome == McpOutcome.CONFLICT
      result.structured.current.version == 9
  }

  def "a value that has never been set has no strategies to change"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> { throw new NotFoundException() }
    when:
      def result = setStrategy([version: 1, strategy: 'isaan', value: false])
    then:
      0 * values.updateFeatureForEnvironment(*_)
      result.outcome == McpOutcome.INVALID
  }

  def "every tool that changes something belongs to a skill of its own an organisation can switch off, and reading to none"() {
    expect:
      tools.registry.tools.findAll { !it.readOnly }.collectEntries { [it.name, it.skill] } == [
        set_feature_value: McpSkill.FEATURE_VALUES, set_strategy_value: McpSkill.STRATEGY_VALUES,
        retire_feature: McpSkill.RETIRE_FEATURES, create_feature: McpSkill.CREATE_FEATURES,
        update_feature_details: McpSkill.FEATURE_DETAILS]
      tools.registry.tools.findAll { it.readOnly }.every { it.skill == null }
    and: "no skill is left without a tool"
      tools.registry.tools*.skill.findAll { it != null } as Set == McpSkill.values() as Set
  }

  def "strategies are returned with their ids, so one can be chosen by id"() {
    given:
      environments.getEnvironment(envId, _, security) >> env()
      features.getFeatureByKey(appId, 'ALWAYS_WONDER', _, security) >> feature()
      values.getFeatureForEnvironment(envId, 'ALWAYS_WONDER', security) >> strategised(7)
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'ALWAYS_WONDER'], McpScopes.READ)
    then:
      result.structured.value.strategies*.id == ['kk01', 'is02']
      result.structured.value.sharedStrategies*.id == [juadId, fwendId]
  }
}
