package io.featurehub.utils

import org.slf4j.MDC
import spock.lang.Specification

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

class VirtualThreadExecutorsSpec extends Specification {
  def executor = VirtualThreadExecutors.perTask("lingorm-")

  def cleanup() {
    executor.shutdownNow()
    MDC.clear()
  }

  def "each task runs on its own named virtual thread with the submitter's MDC"() {
    given:
      MDC.put("customer", "kornaphat")
    when:
      def first = executor.submit({ [Thread.currentThread().isVirtual(), Thread.currentThread().name, MDC.get("customer")] } as Callable).get(5, TimeUnit.SECONDS)
      MDC.put("customer", "sirilak")
      def second = executor.submit({ [Thread.currentThread().name, MDC.get("customer")] } as Callable).get(5, TimeUnit.SECONDS)
    then:
      first[0] == true
      first[1].startsWith("lingorm-")
      first[2] == "kornaphat"
      second[0] != first[1]
      second[1] == "sirilak"
  }

  def "a task submitted without an MDC sees none, even after one that had one"() {
    given:
      MDC.put("customer", "orm")
      executor.submit({ MDC.get("customer") } as Callable).get(5, TimeUnit.SECONDS)
      MDC.clear()
    when:
      def seen = executor.submit({ MDC.get("customer") } as Callable).get(5, TimeUnit.SECONDS)
    then:
      seen == null
  }

  def "a failing task fails its own future and does not stop the executor"() {
    when:
      executor.submit({ throw new IllegalStateException("char-siu burnt") } as Callable).get(5, TimeUnit.SECONDS)
    then:
      def e = thrown(ExecutionException)
      e.cause.message == "char-siu burnt"
    and:
      executor.submit({ "juad" } as Callable).get(5, TimeUnit.SECONDS) == "juad"
  }

  def "shutdown stops new work and waits for running work"() {
    given:
      def running = executor.submit({ Thread.sleep(200); "tofu" } as Callable)
    when:
      executor.shutdown()
    then:
      executor.isShutdown()
      executor.awaitTermination(5, TimeUnit.SECONDS)
      running.get() == "tofu"
  }
}
