package io.featurehub.lifecycle

import org.glassfish.jersey.server.ApplicationHandler
import org.glassfish.jersey.server.ResourceConfig
import org.glassfish.jersey.server.spi.Container
import spock.lang.Specification

import java.util.function.Consumer

/**
 * A listener registered for startup and shutdown (LifecycleListeners.wrap) must be shut down as the instance that
 * was started, or whatever it started (connections, timers) is never stopped.
 */
class LifecycleListenersSpec extends Specification {
  static List<KwongTimer> created = []

  static class KwongTimer implements LifecycleStarted, LifecycleShutdown {
    boolean running = false
    boolean stopped = false

    KwongTimer() { created << this }

    void started() { running = true }

    void shutdown() { stopped = true; running = false }
  }

  static class OrmShutdownOnly implements LifecycleShutdown {
    static int shutdowns = 0

    void shutdown() { shutdowns++ }
  }

  Container container

  // listeners can't be unregistered, and the lifecycle manager is shared with every other spec in this JVM, so the
  // ones registered here only do anything during their own test
  boolean listening = true

  def setup() {
    created.clear()
    OrmShutdownOnly.shutdowns = 0
    // a real (empty) application, whose HK2 locator creates the listeners
    def handler = new ApplicationHandler(new ResourceConfig())
    def configuration = new ResourceConfig()
      .property(LifecycleListeners.START_KEY, [KwongTimer])
      .property(LifecycleListeners.SHUTDOWN_KEY, [KwongTimer, OrmShutdownOnly])
    container = Mock(Container)
    container.applicationHandler >> handler
    container.configuration >> configuration
  }

  def cleanup() {
    listening = false
  }

  private void listen(Closure whenChanging) {
    ApplicationLifecycleManager.@Companion.registerListener({ LifecycleTransition t ->
      if (listening) {
        whenChanging(t)
      }
    } as Consumer)
  }

  def "the listener that was started is the one shut down"() {
    given:
      def listeners = new LifecycleListeners()
    when:
      listeners.onStartup(container)
    then:
      created.size() == 1
      created[0].running
    when:
      listeners.onShutdown(container)
    then: "no second instance was made, and the started one stopped"
      created.size() == 1
      created[0].stopped
      !created[0].running
    and: "a shutdown-only listener still runs"
      OrmShutdownOnly.shutdowns == 1
  }

  def "a listener can register while a status change is being sent out"() {
    given:
      def original = ApplicationLifecycleManager.@Companion.getStatus()
      def seen = []
      listen { LifecycleTransition t ->
        seen << t.next
        // registering from inside the notification used to be a concurrent modification risk
        listen { LifecycleTransition ignored -> }
      }
    when:
      ApplicationLifecycleManager.@Companion.updateStatus(LifecycleStatus.STARTED)
    then:
      noExceptionThrown()
      seen == [LifecycleStatus.STARTED]
    cleanup:
      ApplicationLifecycleManager.@Companion.updateStatus(original)
  }

  def "a status set by a listener while a change is sent out is not overwritten by that change"() {
    given: "a listener that, as the host does when it stops, has Jersey report TERMINATED during TERMINATING"
      def original = ApplicationLifecycleManager.@Companion.getStatus()
      def transitions = []
      listen { LifecycleTransition t ->
        transitions << "${t.current}->${t.next}".toString()
        if (t.next == LifecycleStatus.TERMINATING) {
          ApplicationLifecycleManager.@Companion.updateStatus(LifecycleStatus.TERMINATED)
        }
      }
      ApplicationLifecycleManager.@Companion.updateStatus(LifecycleStatus.STARTED)
    when:
      ApplicationLifecycleManager.@Companion.updateStatus(LifecycleStatus.TERMINATING)
    then: "the status is the last one listeners were told of"
      ApplicationLifecycleManager.@Companion.getStatus() == LifecycleStatus.TERMINATED
      transitions.takeRight(2) == ["STARTED->TERMINATING", "TERMINATING->TERMINATED"]
    when: "the listener is finished with"
      listening = false
      ApplicationLifecycleManager.@Companion.updateStatus(LifecycleStatus.TERMINATING)
    then: "it no longer changes the status for anyone else"
      ApplicationLifecycleManager.@Companion.getStatus() == LifecycleStatus.TERMINATING
    cleanup:
      ApplicationLifecycleManager.@Companion.updateStatus(original)
  }
}
