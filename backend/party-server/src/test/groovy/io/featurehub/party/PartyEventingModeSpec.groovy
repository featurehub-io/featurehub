package io.featurehub.party

import spock.lang.Specification

class PartyEventingModeSpec extends Specification {
  def "localhost nats urls are detected"() {
    expect:
      PartyEventingMode.INSTANCE.isLocalhost(url) == local
    where:
      url                           | local
      'nats://localhost:4222'       | true
      'nats://127.0.0.1:4222'       | true
      'localhost:4222'              | true
      'nats://[::1]:4222'           | true
      'nats://LOCALHOST'            | true
      'nats://127.0.0.2:4222'       | true
      'nats://0.0.0.0:4222'         | true
      'nats://lingling.localhost'   | true
      'nats://nats-ormkorn:4222'    | false
      'nats://kohn-kaen.isaan:4222' | false
      'tls://10.0.0.5:4222'         | false
  }

  def "a localhost nats that comes up during the wait is accepted"() {
    given:
      def attempts = 0
    expect:
      PartyEventingMode.INSTANCE.anyReachable(['nats://localhost:4222'], 5000) { String url -> ++attempts >= 2 }
      attempts == 2
  }

  def "a localhost nats that never comes up is rejected once the wait runs out"() {
    given:
      def attempts = 0
    expect:
      !PartyEventingMode.INSTANCE.anyReachable(['nats://localhost:4222'], 0) { String url -> attempts++; false }
      attempts == 1
  }
}
