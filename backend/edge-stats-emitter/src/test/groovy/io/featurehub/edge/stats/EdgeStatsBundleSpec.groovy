package io.featurehub.edge.stats

import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.sse.stats.model.EdgeApiKeyType
import io.featurehub.sse.stats.model.EdgeApiStat
import io.featurehub.sse.stats.model.EdgeHitResultType
import io.featurehub.sse.stats.model.EdgeHitSourceType
import io.featurehub.sse.stats.model.EdgeStatApiKey
import io.featurehub.sse.stats.model.EdgeStatsBundle
import spock.lang.Specification

import java.time.OffsetDateTime

class EdgeStatsBundleSpec extends Specification {
  def "a bundle keeps the type of each key when it is written and read back"() {
    given:
      def bundle = new EdgeStatsBundle().timestamp(OffsetDateTime.now()).misses(0)
        .apiKeys([new EdgeStatApiKey().environmentId(UUID.randomUUID()).serviceKeyId('kwong').keyType(keyType)
          .counters([new EdgeApiStat().count(1).resultType(EdgeHitResultType.SUCCESS).hitType(EdgeHitSourceType.POLL)])])
    when:
      def json = CacheJsonMapper.mapper.writeValueAsString(bundle)
      def read = CacheJsonMapper.mapper.readValue(json, EdgeStatsBundle)
    then: "it is sent under its short name"
      json.contains("\"kt\":\"${wireValue}\"")
      read.apiKeys*.keyType == [keyType]
    where:
      keyType               || wireValue
      EdgeApiKeyType.CLIENT || 'client'
      EdgeApiKeyType.SERVER || 'server'
  }

  def "a bundle from an older Edge, which has no key type, is read with the key type unknown"() {
    given:
      def json = '''{"timestamp":"2026-12-05T07:52:47Z","misses":0,"apiKeys":[
        {"eId":"5d3f2f5e-6a0b-4d6c-9d3a-0c1b2a3d4e5f","sId":"kwong-pastry-isaan",
         "counters":[{"count":3,"resultType":"success","hitType":"poll"}]}]}'''
    when:
      def read = CacheJsonMapper.mapper.readValue(json, EdgeStatsBundle)
    then:
      read.apiKeys.size() == 1
      read.apiKeys[0].keyType == null
      read.apiKeys[0].serviceKeyId == 'kwong-pastry-isaan'
      read.apiKeys[0].counters*.count == [3L]
  }
}
