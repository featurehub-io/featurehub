package io.featurehub.edge.bucket

import io.featurehub.edge.client.ClientConnection
import io.featurehub.edge.client.EjectHandler
import spock.lang.Specification

import java.util.concurrent.Executor

class TimedBucketSpec extends Specification {
  Executor direct = { Runnable r -> r.run() } as Executor
  TimedBucket bucket = new TimedBucket(TimerBucketPurpose.DROP_CONNECTIONS, 3, direct)

  ClientConnection connection(List<EjectHandler> handlers = []) {
    def id = UUID.randomUUID()
    return Mock(ClientConnection) {
      connectionId() >> id
      registerEjection(_) >> { args -> handlers << args[0]; UUID.randomUUID() }
    }
  }

  def "expiring closes every connection once, and the bucket then refuses new ones"() {
    given:
      def ling = connection()
      def orm = connection()
      def late = connection()
      bucket.addConnection(ling)
      bucket.addConnection(orm)
    when:
      bucket.expireConnections()
    then:
      1 * ling.close()
      1 * orm.close()
      bucket.numConnections() == 0
    when: "a request thread that found the bucket before it expired adds to it"
      def added = bucket.addConnection(late)
    then: "it is refused, so it can be put in a bucket that will expire it"
      !added
      0 * late.close()
      bucket.numConnections() == 0
  }

  def "a connection that closes on its own is taken out of the bucket"() {
    given:
      def handlers = []
      def fiona = connection(handlers)
      bucket.addConnection(fiona)
    when: "the client goes away"
      handlers.each { it.eject(fiona) }
    then:
      bucket.numConnections() == 0
  }

  def "heartbeats go to every connection in the bucket"() {
    given:
      def uni = connection()
      def tofu = connection()
      bucket.addConnection(uni)
      bucket.addConnection(tofu)
    when:
      bucket.ensureConnectionsInBucketAreActive()
    then:
      1 * uni.heartbeat()
      1 * tofu.heartbeat()
  }
}
