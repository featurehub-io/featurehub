package io.featurehub.dacha2

import cd.connect.app.config.ThreadLocalConfigurationSource
import io.featurehub.dacha.model.CacheEnvironment
import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.CacheFeature
import io.featurehub.dacha.model.CacheFeatureValue
import io.featurehub.dacha.model.CacheServiceAccount
import io.featurehub.dacha.model.CacheServiceAccountPermission
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.dacha.model.PublishFeatureValue
import io.featurehub.dacha.model.PublishServiceAccount
import io.featurehub.dacha2.api.Dacha2ServiceClient
import io.featurehub.mr.model.Dacha2Environment
import io.featurehub.mr.model.Dacha2ServiceAccount
import io.featurehub.mr.model.RoleType
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.ServerErrorException
import spock.lang.Specification

class Dacha2NewCacheImplSpec extends Specification {
  Dacha2ServiceClient api
  Dacha2NewCacheImpl cache
  FeatureValuesFactory fvFactory
  UUID envId
  UUID serviceAccountId
  String apiKeyClientSide
  String apiKeyServerSide


  def setup() {
    api = Mock()
    fvFactory = new FeatureValuesFactoryImpl()
    cache = new Dacha2NewCacheImpl(api, fvFactory)

    envId = UUID.randomUUID()
    serviceAccountId = UUID.randomUUID()
    apiKeyClientSide = "1234*1"
    apiKeyServerSide = "1234"
  }

  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
    cache.closeCache()
  }

  CacheServiceAccount basicServiceAccount() {
    return new CacheServiceAccount().id(serviceAccountId)
      .apiKeyClientSide(apiKeyClientSide).apiKeyServerSide(apiKeyServerSide)
      .version(1)
  }

  CacheServiceAccount saNoPermissions() {
    return basicServiceAccount().permissions([
      new CacheServiceAccountPermission()
        .environmentId(envId)
        .permissions([])
    ])
  }

  CacheServiceAccount saWithPermission() {
    return basicServiceAccount().permissions([
      new CacheServiceAccountPermission()
        .environmentId(envId)
        .permissions([RoleType.CHANGE_VALUE])
    ])
  }

  PublishServiceAccount publishedServiceAccount() {
    return new PublishServiceAccount()
      .action(PublishAction.CREATE)
      .serviceAccount(saWithPermission())
  }

  PublishEnvironment publishedEnvironment() {
    new PublishEnvironment()
      .action(PublishAction.CREATE)
      .environment(new CacheEnvironment().version(1).id(envId))
      .featureValues([])
  }

  Dacha2Environment apiEnvironment() {
    return new Dacha2Environment().env(publishedEnvironment())
  }

  Dacha2ServiceAccount apiServiceAccount() {
    return new Dacha2ServiceAccount().serviceAccount(saWithPermission())
  }

  def "basic successful get test with key"() {
    given:
      def key = 'interpol'
      cache.apiKey = key
    and: "we have mocked the apikey and env id"
      def pubEnv = apiEnvironment()
      def serviceAccount = apiServiceAccount()
    when:
      def result = cache.getFeatureCollection(envId, apiKeyClientSide, true)
    then:
      result.features.environment.environment.id == envId
      1 * api.getEnvironment(envId, key) >> pubEnv
      1 * api.getServiceAccount(apiKeyClientSide, key) >> serviceAccount
  }

  def "basic successful get test"() {
    given: "we have mocked the apikey and env id"
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([]))
      def serviceAccount = new Dacha2ServiceAccount().serviceAccount(saWithPermission())
    when:
      def result = cache.getFeatureCollection(envId, apiKeyClientSide, true)
    then:
      result.features.environment.environment.id == envId
      1 * api.getEnvironment(envId, null) >> pubEnv
      1 * api.getServiceAccount(apiKeyClientSide, null) >> serviceAccount
  }

  def "when we ask for a feature and then receive an update for a feature it still is not available"() {
    when: "we ask for a feature"
      def result = cache.getFeatureCollection(envId, apiKeyClientSide, true)
    and: "then we publish an update"
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.CREATE)
        .environmentId(envId).feature(new CacheEnvironmentFeature().feature(new CacheFeature().version(1).id(UUID.randomUUID()).key("fred"))))
    and: "get the update again"
      def result2 = cache.getFeatureCollection(envId, apiKeyClientSide, true)
    then:
      result == null
      result2 == null
      1 * api.getServiceAccount(apiKeyClientSide, null) >> { throw new NotFoundException() }
  }

  def "if the cache all streamed data is off, when we send an update it won't get stored"() {
    given: "caching is off"
      ThreadLocalConfigurationSource.createContext([
        "dacha2.cache.all-updates": "false"
      ])
    and: "we have the dacha2 cache"
      cache = new Dacha2NewCacheImpl(api, fvFactory)
    and: "we have a new environment"
      def env = publishedEnvironment()
    when: "we publish an environment"
      cache.updateEnvironment(env)
      cache.resetMetricCounters()
    then:
      cache.gaugeEnvironmentCache.get() == 0
    when: "we publish a service account"
      cache.updateServiceAccount(publishedServiceAccount())
      cache.resetMetricCounters()
    then:
      cache.gaugeServiceAccountKeyCache.get() == 0
      cache.gaugeServiceAccountCache.get() == 0
    when:
      def result = cache.getFeatureCollection(envId, apiKeyClientSide, true)
      cache.resetMetricCounters()
    then:
      cache.gaugeEnvironmentCache.get() == 1
      cache.gaugeServiceAccountCache.get() == 1
      cache.gaugeServiceAccountKeyCache.get() == 2
      1 * api.getEnvironment(envId, null) >> apiEnvironment()
      1 * api.getServiceAccount(apiKeyClientSide, null) >> apiServiceAccount()

  }

  def "we ask for a valid environment service-account and then receive a valid feature update and the update flows through"() {
    given: "we have mocked the apikey and env id"
      def featureId = UUID.randomUUID()
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([new CacheEnvironmentFeature().feature(
          new CacheFeature().id(featureId).key("fred").version(1))]))
      def serviceAccount = new Dacha2ServiceAccount().serviceAccount(saWithPermission())
    when: "we ask using the client side key"
      def result = cache.getFeatureCollection(envId, apiKeyClientSide, true)
      def features1 = result.features.features[0].copy()    // internals will change, so we ask for a copy
    and: "we then send an update to the data"
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.UPDATE)
        .environmentId(envId).feature(new CacheEnvironmentFeature()
        .feature(new CacheFeature().key("fred").id(featureId).version(1))
        .value(new CacheFeatureValue().value("hello").version(1))))
    and: "we ask for the results using the server side key"
      def result2 = cache.getFeatureCollection(envId, apiKeyServerSide, true)
      def features2 = result2.features.features[0]
    then:
      result.features.toString() != null // just test this works
      result.perms.permissions == [RoleType.CHANGE_VALUE]
      result.serviceAccountId == serviceAccountId
      result.features.environment.environment.id == envId
      result.features.features.size() == 1
      features1.value == null
      features2.value.value == 'hello'
      features2.value.version == 1
      1 * api.getEnvironment(envId, null) >> pubEnv
      1 * api.getServiceAccount(apiKeyClientSide, null) >> serviceAccount
  }

  def "we ask for a valid environment service-account and then receive a invalid feature update and the update doesnt through"() {
    given: "we have mocked the apikey and env id"
      def featureId = UUID.randomUUID()
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([new CacheEnvironmentFeature()
                          .feature(
                            new CacheFeature().id(featureId).key("fred").version(featureVersion1)
                          ).value(new CacheFeatureValue().value("hello").version(1))]))
      def serviceAccount = new Dacha2ServiceAccount().serviceAccount(saWithPermission())
    when: "we ask using the client side key"
      cache.getFeatureCollection(envId, apiKeyClientSide, true)
    and: "we then send an older feature but newer feature values"
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.UPDATE)
        .environmentId(envId).feature(new CacheEnvironmentFeature()
        .feature(new CacheFeature().id(featureId).key("fred").version(featureVersion2))
        .value(new CacheFeatureValue().value("hello").version(1))))
    and: "we ask for the results using the server side key"
      def result = cache.getFeatureCollection(envId, apiKeyServerSide, true)
    then:
      result.features.features[0].feature.version == featureVersion
      result.features.features[0].value.version == 1
      result.features.features[0].value.value == 'hello'
      1 * api.getEnvironment(envId, null) >> pubEnv
      1 * api.getServiceAccount(apiKeyClientSide, null) >> serviceAccount
    where:
      featureVersion1 | featureVersion2 | featureVersion
      1               | 0               | 1
      1               | 2               | 2
  }

  def "we ask for a valid environment service-account and then valid or invalid updates"() {
    given: "we have mocked the apikey and env id"
      def featureId = UUID.randomUUID()
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([new CacheEnvironmentFeature()
                          .feature(new CacheFeature().id(featureId).key("fred").version(1))
                          .value(new CacheFeatureValue().value("pook").version(version1))]))

      def serviceAccount = new Dacha2ServiceAccount().serviceAccount(saWithPermission())
    when: "we ask using the client side key"
      def originalEtag = cache.getFeatureCollection(envId, apiKeyClientSide, true).features.etag
    and: "we then send an older feature but newer feature values"
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.UPDATE)
        .environmentId(envId).feature(new CacheEnvironmentFeature()
        .feature(new CacheFeature().id(featureId).key("fred").version(1))
        .value(new CacheFeatureValue().value("hello").version(version2))))
    and: "we ask for the results using the server side key"
      def result = cache.getFeatureCollection(envId, apiKeyServerSide, true)
    then:
      result.features.features[0].feature.version == 1
      result.features.features[0].value.version == version
      result.features.features[0].value.value == value
      etagsSame ? (originalEtag == result.features.etag) : (originalEtag != result.features.etag)  // it didn't change
      1 * api.getEnvironment(envId, null) >> pubEnv
      1 * api.getServiceAccount(apiKeyClientSide, null) >> serviceAccount

    where:
      version1 | version2 | version | value   | etagsSame
      2        | 1        | 2       | "pook"  | true
      1        | 2        | 2       | "hello" | false
  }

  def "we ask for a valid environment service-account and then receive a valid feature delete and the update flows through, etags change"() {
    given: "we have mocked the apikey and env id"
      def featureId = UUID.randomUUID()
      def envFeature = new CacheEnvironmentFeature()
          .feature(new CacheFeature().id(featureId).key("fred").version(1))
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([envFeature]))
      def serviceAccount = new Dacha2ServiceAccount().serviceAccount(saWithPermission())
    when: "we test if the feature is there"
      def originalFeatures = cache.getFeatureCollection(envId, apiKeyServerSide, true)
      def originaletag = originalFeatures.features.etag
      def foundOnCreation = originalFeatures?.features?.features?.find({it.feature.id == featureId}) != null
    and: "we send an update to delete it"
      cache.updateFeature(new PublishFeatureValue().action(PublishAction.DELETE).environmentId(envId).feature(envFeature))
      def featureCache = cache.getFeatureCollection(envId, apiKeyServerSide, true)
      def newetag = featureCache.features.etag
    then:
      foundOnCreation
      featureCache.features.features.find({it.feature.id == featureId}) == null
      originaletag != null
      originaletag != newetag
      1 * api.getEnvironment(envId, null) >> pubEnv
      1 * api.getServiceAccount(apiKeyServerSide, null) >> serviceAccount
  }

  def "we update an environment and then do so again and it update"() {
    given: "we have mocked the apikey and env id"
      def pubEnv = new PublishEnvironment()
        .action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(version1))
        .featureValues([])
    and: "we have an update ready"
      def pub = new PublishEnvironment()
        .action(PublishAction.UPDATE)
        .environment(new CacheEnvironment().id(envId).version(version2))
        .featureValues([])
    and: "we have a service account"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE).serviceAccount(saWithPermission()))
    when: "i send an update"
      cache.updateEnvironment(pubEnv)
    and: "send a bad update"
      cache.updateEnvironment(pub)
    then: "we are still on version 2"
      cache.getFeatureCollection(envId, apiKeyServerSide, true).features.environment.environment.version == result
    where:
      version1 | version2 | result
      2        | 1        | 2
      1        | 2        | 2
  }

  def "we ask for a valid environment service-account, which is then deleted, and then re-added, so it is asked for again"() {
    given: "we have mocked the apikey and env id"
      def featureId = UUID.randomUUID()
      def envFeature = new CacheEnvironmentFeature()
        .feature(new CacheFeature().id(featureId).key("fred").version(1))
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([envFeature]))
      def serviceAccount = new Dacha2ServiceAccount().serviceAccount(saWithPermission())
    when: "we get the collection, causing the cache to fill"
      cache.getFeatureCollection(envId, apiKeyServerSide, true)
    and: "we send a delete for the environment"
      cache.updateEnvironment(new PublishEnvironment().action(PublishAction.DELETE)
          .environment(new CacheEnvironment().id(envId)))
      def result = cache.isEnvironmentPresent(envId)
    and: "we republish the environment"
      cache.updateEnvironment(new PublishEnvironment().action(PublishAction.UPDATE)
          .environment(new CacheEnvironment().id(envId).version(2))
          .featureValues([envFeature])
      )
      def resultWith = cache.getFeatureCollection(envId, apiKeyServerSide, true)
    then:
      !result
      resultWith != null
      // just after a delete an update could be from before it, so it is not trusted: MR is asked again
      2 * api.getEnvironment(envId, null) >> pubEnv
      1 * api.getServiceAccount(apiKeyServerSide, null) >> serviceAccount
  }

  def "sending updates to service accounts works as expected"() {
    given: "we have an environment"
      def pubEnv = new PublishEnvironment()
        .action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([])
    and: "a service account"
      def sa = saWithPermission()
    and: "a remove permission variant"
      def saNoPerm = saNoPermissions()
    when: "we update the cache"
      cache.updateEnvironment(pubEnv)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(sa))
      def result = cache.getFeatureCollection(envId, sa.apiKeyServerSide, true)
    and: "then send the update removing access"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE).serviceAccount(saNoPerm))
      def result2 = cache.getFeatureCollection(envId, sa.apiKeyClientSide, true)
      def result3 = cache.getFeatureCollection(envId, sa.apiKeyServerSide, true)
    and: "then send another update adding it back"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE).serviceAccount(saWithPermission().version(2)))
      def result4 = cache.getFeatureCollection(envId, sa.apiKeyServerSide, true)
    then:
      result != null
      result2 == null
      result3 == null
      result4 != null
      0 * _
  }

  def "we delete a service account that exists and confirm we cannot access it"() {
    given: "we have an environment"
      def pubEnv = new PublishEnvironment()
        .action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([])
    and: "a service account"
      def sa = saWithPermission()
    when: "we update the cache"
      cache.updateEnvironment(pubEnv)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(sa))
      def result = cache.getFeatureCollection(envId, sa.apiKeyServerSide, true)
    and: "then delete the service account"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.DELETE).serviceAccount(sa))
      def result2 = cache.getFeatureCollection(envId, sa.apiKeyClientSide, true)
      def result3 = cache.getFeatureCollection(envId, sa.apiKeyServerSide, true)
    then:
      result != null
      result2 == null
      result3 == null
      0 * _
  }


  def "we ask for a valid environment service-account but have no permission and then permission follows and we can get the data"() {
    given: "we have an environment"
      def pubEnv = new PublishEnvironment()
        .action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([])
    and: "a service account"
      def sa = basicServiceAccount()
    when: "we update the cache"
      cache.updateEnvironment(pubEnv)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(sa))
      def result1 = cache.getFeatureCollection(envId, apiKeyServerSide, true)
    and: "then we send a permission variant"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(saWithPermission()))
      def result2 = cache.getFeatureCollection(envId, apiKeyServerSide, true)
    then:
      result1 == null
      result2 != null
  }

  def "a newer environment carrying an older feature value keeps the newer value already received"() {
    given: "the feature kornaphat and its value"
      def featureId = UUID.randomUUID()
      def valueId = UUID.randomUUID()
      def feature = { int version -> new CacheFeature().id(featureId).key("kornaphat").version(version) }
      def value = { int version, boolean v, boolean locked ->
        new CacheFeatureValue().id(valueId).key("kornaphat").version(version).value(v).locked(locked) }
    and: "the environment at version 1, with the value at version 1"
      def envV1 = new PublishEnvironment()
        .action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([new CacheEnvironmentFeature().feature(feature(1)).value(value(1, false, true))])
    and: "the environment at version 2, read by MR before the value changed (or after, for the second case)"
      def envV2 = new PublishEnvironment()
        .action(PublishAction.UPDATE)
        .environment(new CacheEnvironment().id(envId).version(2))
        .featureValues([new CacheEnvironmentFeature().feature(feature(envFeatureVersion))
                          .value(value(envValueVersion, envValue, true))])
    when: "the environment is cached, with a service account"
      cache.updateEnvironment(envV1)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(saWithPermission()))
    and: "the value changes to version 2"
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.UPDATE)
        .environmentId(envId)
        .feature(new CacheEnvironmentFeature().feature(feature(1)).value(value(2, true, false))))
      def etagAfterChange = cache.getFeatureCollection(envId, apiKeyServerSide, true).features.etag
    and: "the newer environment arrives"
      cache.updateEnvironment(envV2)
    then:
      def collection = cache.getFeatureCollection(envId, apiKeyServerSide, true).features
      collection.environment.environment.version == 2
      def kornaphat = collection.features.find { it.feature.key == "kornaphat" }
      kornaphat.value.version == resultVersion
      kornaphat.value.value == resultValue
      kornaphat.feature.version == resultFeatureVersion
      (collection.etag == etagAfterChange) == sameEtag
      collection.environment.featureValues.find { it.feature.key == "kornaphat" }.value.version == resultVersion
    where:
      envFeatureVersion | envValueVersion | envValue || resultVersion | resultValue | resultFeatureVersion | sameEtag
      1                 | 1               | false    || 2             | true        | 1                    | true
      2                 | 1               | false    || 2             | true        | 2                    | false
      1                 | 3               | false    || 3             | false       | 1                    | false
  }

  def "a feature created after the environment's feature list was read survives that list arriving after it"() {
    given: "the environment with the feature orm"
      def ormId = UUID.randomUUID()
      def orm = { new CacheEnvironmentFeature().feature(new CacheFeature().id(ormId).key("orm").version(1)) }
      def listV = { int version -> new PublishEnvironment()
        .action(PublishAction.UPDATE)
        .environment(new CacheEnvironment().id(envId).version(version))
        .featureValues([orm()]) }
      cache.updateEnvironment(listV(1))
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(saWithPermission()))
    when: "the feature kwong is created, and its CREATE arrives first"
      def kwongId = UUID.randomUUID()
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.CREATE)
        .environmentId(envId)
        .feature(new CacheEnvironmentFeature().feature(new CacheFeature().id(kwongId).key("kwong").version(1))))
    and: "then a list MR read before kwong existed, at the same or a newer version"
      cache.updateEnvironment(listV(listVersion))
    then:
      def collection = cache.getFeatureCollection(envId, apiKeyServerSide, true).features
      collection.features*.feature*.key.sort() == ["kwong", "orm"]
    when: "kwong is then deleted"
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.DELETE)
        .environmentId(envId)
        .feature(new CacheEnvironmentFeature().feature(new CacheFeature().id(kwongId).key("kwong").version(1))))
    and: "and the list arrives again"
      cache.updateEnvironment(listV(listVersion + 1))
    then: "it stays deleted"
      cache.getFeatureCollection(envId, apiKeyServerSide, true).features.features*.feature*.key == ["orm"]
    where:
      listVersion << [1, 2]
  }

  def "an existing environment receives a new feature"() {
    given: "we have an environment"
      def pubEnv = new PublishEnvironment()
        .action(PublishAction.CREATE)
        .environment(new CacheEnvironment().id(envId).version(1))
        .featureValues([])
    and: "a service account"
      def sa = saWithPermission()
    when: "we update the cache"
      cache.updateEnvironment(pubEnv)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(sa))
    and: "we send a feature update which adds a feature"
      cache.updateFeature(new PublishFeatureValue()
        .action(PublishAction.CREATE)
        .environmentId(envId).feature(new CacheEnvironmentFeature().feature(new CacheFeature().version(1).id(UUID.randomUUID()).key("fred"))))
    then:
      cache.getFeatureCollection(envId, apiKeyServerSide, true).features.features.find({it.feature.key == 'fred'})
      cache.findEnvironment(envId) != null
  }

  def "getting an environment by API fails to find it - not found"() {
    given: "a service account"
      def sa = saWithPermission()
    when: "we update the cache"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(sa))
      def result1 = cache.getFeatureCollection(envId, apiKeyServerSide, true)
      def result2 = cache.getFeatureCollection(envId, apiKeyServerSide, true)  // do it twice to confirm we are in the  miss cache
    then:
      result1 == null
      result2 == null
      1 * api.getEnvironment(envId, null) >> { throw new NotFoundException() }
      0 * _
  }

  def "getting an environment by API fails with server error"() {
    given: "a service account"
      def sa = saWithPermission()
    when: "we update the cache"
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(sa))
      def result1 = cache.getFeatureCollection(envId, apiKeyServerSide, true)
      def result2 = cache.getFeatureCollection(envId, apiKeyServerSide, true)  // do it twice to confirm we are not in the  miss cache
    then:
      result1 == null
      result2 == null
      2 * api.getEnvironment(envId, null) >> { throw new ServerErrorException(503) }
      0 * _
  }

  def "changing the service account api key causes inability to get data"() {
    given:
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([]))
      def sa =  saWithPermission()
      def serviceAccount = new Dacha2ServiceAccount().serviceAccount(sa)
    when:
      def result = cache.getFeatureCollection(envId, apiKeyClientSide, true)
    then:
      result != null
      1 * api.getEnvironment(envId, null) >> pubEnv
      1 * api.getServiceAccount(apiKeyClientSide, null) >> serviceAccount
    when:
      def saReset = sa.copy().apiKeyClientSide("1").version(2)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE).serviceAccount(saReset))
    then:
      cache.getFeatureCollection(envId, apiKeyClientSide, true) == null
      cache.getFeatureCollection(envId, "1", true) != null
      cache.getFeatureCollection(envId, apiKeyServerSide, true) != null
    when:
      def saServerReset = saReset.copy().apiKeyServerSide("2").version(3)
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.UPDATE).serviceAccount(saServerReset))
    then:
      cache.getFeatureCollection(envId, "2", true) != null
      cache.getFeatureCollection(envId, apiKeyServerSide, true) == null

  }

  def "removing an environment twice (a recovery eviction and a DELETE) leaves its features off the gauge"() {
    given:
      def envFeature = new CacheEnvironmentFeature().feature(new CacheFeature().id(UUID.randomUUID()).key("fred").version(1))
      def pubEnv = new Dacha2Environment().env(new PublishEnvironment()
        .environment(new CacheEnvironment().id(envId))
        .featureValues([envFeature]))
      api.getEnvironment(envId, null) >> pubEnv
      api.getServiceAccount(apiKeyServerSide, null) >> new Dacha2ServiceAccount().serviceAccount(saWithPermission())
      def gauge = Dacha2NewCacheImpl.gaugeFeaturesInCache
    when: "the environment is loaded"
      cache.getFeatureCollection(envId, apiKeyServerSide, true)
      cache.resetMetricCounters()
    then:
      gauge.get() == 1
    when: "it is evicted by recovery and also deleted by a cloud event"
      cache.invalidateEntries([envId] as Set, [] as Set)
      cache.updateEnvironment(new PublishEnvironment().action(PublishAction.DELETE).environment(new CacheEnvironment().id(envId)))
      cache.invalidateEntries([envId] as Set, [] as Set)
      cache.resetMetricCounters()
    then:
      gauge.get() == 0
      !cache.isEnvironmentPresent(envId)
  }

  // Pub/Sub can deliver two versions of a service account together, and the listener updates the cache from a thread
  // pool, so both updates run at once. The newer version must win, whichever order they finish in.
  def "two versions of a service account arriving at once always leave the newer one in the cache"() {
    given:
      def pool = java.util.concurrent.Executors.newFixedThreadPool(2)
      def otherEnvId = UUID.randomUUID()
      [envId, otherEnvId].each { eId ->
        cache.updateEnvironment(new PublishEnvironment().action(PublishAction.CREATE)
          .environment(new CacheEnvironment().version(1).id(eId)).featureValues([]).serviceAccounts([]))
      }
      def stale = []
    when:
      500.times { i ->
        def saId = UUID.randomUUID()
        def clientKey = "kwong-${i}*client".toString()
        def sa = { int version, List<UUID> envs ->
          new PublishServiceAccount().action(PublishAction.UPDATE).serviceAccount(new CacheServiceAccount().id(saId)
            .version(version).apiKeyClientSide(clientKey).apiKeyServerSide("kwong-${i}-server".toString())
            .permissions(envs.collect { new CacheServiceAccountPermission().environmentId(it).permissions([RoleType.READ]) }))
        }
        def v1 = sa(1, [envId])
        def v2 = sa(2, [envId, otherEnvId])
        def barrier = new java.util.concurrent.CyclicBarrier(2)
        [v1, v2].collect { update -> pool.submit({ barrier.await(); cache.updateServiceAccount(update) } as Runnable) }*.get()
        if (cache.getFeatureCollection(otherEnvId, clientKey, true) == null) {
          stale << i
        }
      }
    then:
      stale == []
    cleanup:
      pool?.shutdownNow()
  }

  def "deleting a service account takes both of its API keys out of the cache"() {
    given:
      def sa = saWithPermission()
      cache.updateEnvironment(publishedEnvironment())
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.CREATE).serviceAccount(sa))
    when:
      cache.updateServiceAccount(new PublishServiceAccount().action(PublishAction.DELETE).serviceAccount(sa))
    then:
      cache.serviceAccountApiKeyCache.getIfPresent(sa.apiKeyClientSide) == null
      cache.serviceAccountApiKeyCache.getIfPresent(sa.apiKeyServerSide) == null
  }
}
