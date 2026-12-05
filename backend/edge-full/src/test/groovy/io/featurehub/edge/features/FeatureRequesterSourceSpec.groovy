package io.featurehub.edge.features

import io.featurehub.dacha.api.DachaApiKeyService
import io.featurehub.edge.KeyParts
import io.featurehub.dacha.model.DachaKeyDetailsResponse
import spock.lang.Specification

class FeatureRequesterSourceSpec extends Specification {
  DachaApiKeyService api
  EdgeConcurrentRequestPool executor
  DachaFeatureRequestSubmitter submitter

  def setup() {
    api = Mock(DachaApiKeyService)
    executor = Mock(EdgeConcurrentRequestPool)
    submitter = Mock(DachaFeatureRequestSubmitter)
  }

  def "I should be able to submit a bunch of notifiers and after the first one, it should trigger an execution event"() {
    given: "i have a key"
      def key = new KeyParts("default", UUID.randomUUID(), "1234")
    and: "a service"
      def service = new FeatureRequesterSource(api, key, executor, submitter)
    when:
      service.add(Mock(FeatureRequestCompleteNotifier))
    then:
      1 * executor.execute(_)
  }

  def "Given I make 10 threaded requests to get the data, only one causes an execution"() {
    given: "i have a key"
      def key = new KeyParts("default", UUID.randomUUID(), "1234")
    and: "a service"
      def service = new FeatureRequesterSource(api, key, executor, submitter)
      def notifier = Mock(FeatureRequestCompleteNotifier)
    when:
      List<Thread> threads = []
      (1..10).each {
        threads.add(new Thread() {
          @Override
          void run() {
            service.add(notifier)
          }
        })
      }
      threads.each { it.start() }
      Thread.sleep(1000)
    then:
      1 * executor.execute(_)
      10 == service.notifyListener.size()
  }

  def "When the executor completes the submitted request, the submitter gets asked to remove the key and "() {
    given: "i have a key"
      def key = new KeyParts("default", UUID.randomUUID(), "1234")
    and: "a service"
      def service = new FeatureRequesterSource(api, key, executor, submitter)
      def notifier = Mock(FeatureRequestCompleteNotifier)
    and:
      def org = UUID.randomUUID()
      def port = UUID.randomUUID()
      def app = UUID.randomUUID()
      def sid = UUID.randomUUID()
    when:
      service.add(notifier)
    then:
      1 * executor.execute({ Runnable task ->
        task.run()
      })
      1 * api.getApiKeyDetails(key.environmentId, key.serviceKey, _) >>
        new DachaKeyDetailsResponse().portfolioId(port).organizationId(org).applicationId(app).serviceKeyId(sid)
      1 * submitter.requestForKeyComplete(service)
      1 * notifier.complete(service)
      key.organisationId == org
      key.portfolioId == port
      key.applicationId == app
      key.serviceKeyId == sid
      service.notifyListener.size() == 0
  }

  def "When a call fails to get the requisite information about the request, it will still clean up the key"() {
    given: "i have a key"
      def key = new KeyParts("default", UUID.randomUUID(), "1234")
    and: "a service"
      def service = new FeatureRequesterSource(api, key, executor, submitter)
      def notifier = Mock(FeatureRequestCompleteNotifier)
    when:
      service.add(notifier)
    then:
      1 * executor.execute({ Runnable task ->
        task.run()
      })
      1 * api.getApiKeyDetails(key.environmentId, key.serviceKey, _) >>
        { -> throw new RuntimeException() }
      1 * submitter.requestForKeyComplete(service)
      1 * notifier.complete(service)
      key.organisationId == null
      key.portfolioId == null
      key.applicationId == null
      key.serviceKeyId == null
      service.notifyListener.size() == 0

  }

  def "a caller that picks up the requester after it has completed is told straight away, not left waiting"() {
    given: "i have a key"
      def key = new KeyParts("default", UUID.randomUUID(), "lingling-kwong")
    and: "a service whose executor we run by hand"
      Runnable task = null
      executor = Mock(EdgeConcurrentRequestPool) {
        1 * execute(_) >> { Runnable r -> task = r }
      }
      def service = new FeatureRequesterSource(api, key, executor, submitter)
      def first = Mock(FeatureRequestCompleteNotifier)
      def late = Mock(FeatureRequestCompleteNotifier)
    and: "the first caller starts the request and it completes"
      service.add(first)
      task.run()
    when: "a caller that got this requester before it was dropped adds itself afterwards"
      service.add(late)
    then: "it is completed immediately with the same result and no new request is made"
      1 * late.complete(service)
      0 * executor.execute(_)
      service.notifyListener.isEmpty()
  }

  def "a notifier that throws does not stop the other notifiers being completed"() {
    given: "i have a key"
      def key = new KeyParts("default", UUID.randomUUID(), "ormkorn")
    and:
      def service = new FeatureRequesterSource(api, key, executor, submitter)
      def broken = Mock(FeatureRequestCompleteNotifier)
      def fine = Mock(FeatureRequestCompleteNotifier)
    when:
      service.add(broken)
      service.add(fine)
    then:
      1 * executor.execute({ Runnable task -> task.run() })
      1 * broken.complete(service) >> { throw new RuntimeException("kwong pastry burnt") }
      1 * fine.complete(service)
  }

  def "notifiers added concurrently with completion are all completed exactly once"() {
    given: "a real executor so completion races the callers"
      def pool = java.util.concurrent.Executors.newFixedThreadPool(4)
      def realExecutor = new EdgeConcurrentRequestPool() {
        void execute(Runnable task) { pool.execute(task) }
      }
    and: "a counter of completions"
      def completions = new java.util.concurrent.atomic.AtomicInteger()
      def notifier = new FeatureRequestCompleteNotifier() {
        void complete(FeatureRequester r) { completions.incrementAndGet() }
      }
    when: "many callers add to the same requester while it completes"
      def key = new KeyParts("default", UUID.randomUUID(), "sethratanapong")
      def service = new FeatureRequesterSource(api, key, realExecutor, submitter)
      def callers = (1..2000).collect { pool.submit({ service.add(notifier) } as Runnable) }
      callers.each { it.get() }
      pool.shutdown()
      pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)
    then: "every caller was completed"
      completions.get() == 2000
  }

  def "if the executor refuses the request, the waiting callers are failed rather than left waiting"() {
    given: "an executor that is shutting down"
      def key = new KeyParts("default", UUID.randomUUID(), "abu-chicken-kwong")
      executor = Mock(EdgeConcurrentRequestPool) {
        execute(_) >> { throw new java.util.concurrent.RejectedExecutionException("char-siu all gone") }
      }
      def service = new FeatureRequesterSource(api, key, executor, submitter)
      def notifier = Mock(FeatureRequestCompleteNotifier)
    when:
      service.add(notifier)
    then: "the caller is completed with the failure and the requester is forgotten"
      1 * notifier.complete(service)
      1 * submitter.requestForKeyComplete(service)
      service.failure instanceof java.util.concurrent.RejectedExecutionException
      service.notifyListener.isEmpty()
  }

  def "if forgetting the requester throws, the waiting callers are still completed"() {
    given: "i have a key"
      def key = new KeyParts("default", UUID.randomUUID(), "juad")
    and:
      def service = new FeatureRequesterSource(api, key, executor, submitter)
      def notifier = Mock(FeatureRequestCompleteNotifier)
    when:
      service.add(notifier)
    then:
      1 * executor.execute(_) >> { Runnable task -> task.run() }
      1 * submitter.requestForKeyComplete(service) >> { throw new RuntimeException("uni is keeping silent") }
      thrown(RuntimeException)
      1 * notifier.complete(service)
  }
}
