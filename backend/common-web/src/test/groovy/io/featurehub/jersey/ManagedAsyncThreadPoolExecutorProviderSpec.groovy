package io.featurehub.jersey

import spock.lang.Specification
import spock.lang.Timeout

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A burst of slow @ManagedAsync requests must not create a thread for each one: the pool is a fixed size with a
 * bounded queue, and once both are full a request runs on the thread that received it.
 */
@Timeout(30)
class ManagedAsyncThreadPoolExecutorProviderSpec extends Specification {
  def cleanup() {
    System.clearProperty("jersey.managed-async.max-threads")
    System.clearProperty("jersey.managed-async.queue-size")
  }

  def "the pool never grows past its maximum, and a request it cannot take runs on the caller's thread"() {
    given: "a pool of 2 threads with room for 1 waiting request"
      System.setProperty("jersey.managed-async.max-threads", "2")
      System.setProperty("jersey.managed-async.queue-size", "1")
      def provider = new ManagedAsyncThreadPoolExecutorProvider()
      def executor = provider.getExecutorService()
    and:
      def release = new CountDownLatch(1)
      def threads = ConcurrentHashMap.newKeySet()
      def finished = new CountDownLatch(5)
      def slowRequest = { ->
        threads.add(Thread.currentThread().name)
        release.await(10, TimeUnit.SECONDS)
        finished.countDown()
      }
    when: "two requests take both threads and a third waits in the queue"
      3.times { executor.execute(slowRequest) }
    and: "a fourth arrives"
      def caller = Thread.currentThread().name
      String ranOn = null
      def callerThread = Thread.start {
        executor.execute({ -> ranOn = Thread.currentThread().name; finished.countDown() })
      }
      callerThread.join(5000)
    then: "it ran on the thread that submitted it, not a new pool thread"
      ranOn == callerThread.name
      ranOn != caller
    when:
      release.countDown()
      executor.execute(slowRequest)
    then: "everything completes, and the pool only ever had its 2 threads"
      finished.await(10, TimeUnit.SECONDS)
      threads.findAll { it.startsWith("fh-jersey-managed-async") }.size() <= 2
    cleanup:
      provider.close()
  }

  def "a missing or invalid setting uses the default"() {
    expect:
      ManagedAsyncThreadPoolExecutorProvider.positive("jersey.managed-async.ling-unset", 7) == 7
    when:
      System.setProperty("jersey.managed-async.max-threads", value)
    then:
      ManagedAsyncThreadPoolExecutorProvider.positive("jersey.managed-async.max-threads", 200) == expected
    where:
      value  || expected
      "16"   || 16
      " 8 "  || 8
      "0"    || 200
      "-3"   || 200
      "lots" || 200
  }
}
