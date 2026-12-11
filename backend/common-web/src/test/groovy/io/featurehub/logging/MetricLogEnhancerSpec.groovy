package io.featurehub.logging

import io.prometheus.client.CollectorRegistry
import spock.lang.Specification

class MetricLogEnhancerSpec extends Specification {
  MetricLogEnhancer enhancer

  def setup() {
    enhancer = new MetricLogEnhancer()
    enhancer.getMapPriority() // pre-creates the counters
  }

  double count(String level) {
    def registry = CollectorRegistry.defaultRegistry
    return registry.getSampleValue("loglevel_${level}_total".toString()) ?: registry.getSampleValue("loglevel_${level}".toString()) ?: 0
  }

  def "a level written as #key (the #format log format) is counted"() {
    given:
      def before = count(level)
    when:
      enhancer.map([:], [(key): level.toUpperCase(), message: 'kwong pastry is out of stock'], [])
    then:
      count(level) == before + 1
    where:
      format     | key        | level
      'standard' | 'priority' | 'error'
      'standard' | 'priority' | 'warn'
      'google'   | 'severity' | 'error'
      'google'   | 'severity' | 'warn'
  }

  def "a log with no level counts nothing"() {
    given:
      def before = ['error', 'warn', 'info'].collect { count(it) }
    when:
      enhancer.map([:], [message: 'always wonder'], [])
    then:
      ['error', 'warn', 'info'].collect { count(it) } == before
  }
}
