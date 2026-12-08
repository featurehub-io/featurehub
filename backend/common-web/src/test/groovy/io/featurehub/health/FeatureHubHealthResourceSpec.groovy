package io.featurehub.health

import io.featurehub.lifecycle.ApplicationLifecycleManager
import io.featurehub.lifecycle.LifecycleStatus
import org.glassfish.hk2.api.ServiceLocator
import spock.lang.Specification

/**
 * Liveness is the process's own state only: a failing health source (a database blip, a messaging outage) must not
 * fail it, or every pod would be restarted at once. Readiness checks every health source.
 */
class FeatureHubHealthResourceSpec extends Specification {
  LifecycleStatus original
  ServiceLocator locator
  boolean databaseHealthy

  // Groovy reads ApplicationLifecycleManager.Companion as the nested class, not the companion object
  static lifecycle() { ApplicationLifecycleManager.@Companion }

  def setup() {
    original = lifecycle().getStatus()
    databaseHealthy = true
    def database = Stub(HealthSource) {
      getHealthy() >> { databaseHealthy }
      getSourceName() >> "kwong-db"
    }
    locator = Mock(ServiceLocator)
    locator.getAllServices(HealthSource) >> [database]
  }

  def cleanup() {
    lifecycle().updateStatus(original)
  }

  def "a failing health source fails readiness but not liveness"() {
    given:
      lifecycle().updateStatus(LifecycleStatus.STARTED)
      def resource = new FeatureHubHealthResource(locator)
    when:
      databaseHealthy = false
    then:
      resource.liveness().status == 200
      resource.readyness().status == 500
      resource.readyness2().status == 500
    when: "the database recovers"
      databaseHealthy = true
    then:
      resource.liveness().status == 200
      resource.readyness().status == 200
  }

  def "liveness follows the process's lifecycle: alive while starting or started"() {
    given:
      def resource = new FeatureHubHealthResource(locator)
    when:
      lifecycle().updateStatus(status)
    then:
      resource.liveness().status == expected
    where:
      status                      || expected
      LifecycleStatus.STARTING    || 200
      LifecycleStatus.STARTED     || 200
      LifecycleStatus.TERMINATING || 500
      LifecycleStatus.TERMINATED  || 500
  }

  def "the health sources are looked up once"() {
    given:
      def resource = new FeatureHubHealthResource(locator)
    when:
      resource.readyness()
      resource.readyness()
    then:
      1 * locator.getAllServices(HealthSource) >> []
  }
}
