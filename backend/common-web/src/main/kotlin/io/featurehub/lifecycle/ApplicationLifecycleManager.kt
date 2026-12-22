package io.featurehub.lifecycle

import org.glassfish.jersey.server.monitoring.ApplicationEvent
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer

enum class LifecycleStatus {
  STARTING,
  STARTED,
  TERMINATING,
  TERMINATED
}

class LifecycleTransition(val current: LifecycleStatus, val next: LifecycleStatus, val appEvent: ApplicationEvent?)

class ApplicationLifecycleManager {
  companion object {
    @Volatile
    private var savedAppEvent: ApplicationEvent? = null
    // read from request threads (health checks) while the lifecycle thread changes it
    @Volatile
    private var status: LifecycleStatus = LifecycleStatus.STARTING
    // the last status listeners were told of. A listener can change the status while it is told of a change (the
    // host, stopping on TERMINATING, has Jersey report TERMINATED), so this moves on before the listeners run.
    @Volatile
    private var announced: LifecycleStatus = LifecycleStatus.STARTING
    // listeners can register while a status change is being sent out
    private val stateChangeListeners: MutableList<Consumer<LifecycleTransition>> = CopyOnWriteArrayList()
    private val log: Logger = LoggerFactory.getLogger(ApplicationLifecycleManager::class.java)

    init {
      Runtime.getRuntime().addShutdownHook(Thread {
        updateStatus(LifecycleStatus.TERMINATING)
      })
    }

    fun getStatus(): LifecycleStatus {
      return status
    }

    fun registerListener(trans: Consumer<LifecycleTransition>) {
      stateChangeListeners.add(trans)
    }

    fun updateStatus(newStatus: LifecycleStatus, appEvent: ApplicationEvent?) {
      log.debug("Setting status to {}", newStatus)
      savedAppEvent = appEvent ?: savedAppEvent
      val trans = LifecycleTransition(announced, newStatus, savedAppEvent)
      announced = newStatus
      val listeners = stateChangeListeners.toList()

      listeners.forEach { s ->
        try {
          s.accept(trans)
        } catch (var4: RuntimeException) {
          log.error("Failed to notify of state change: {}", trans, var4)
          if (newStatus == LifecycleStatus.STARTED) {
            System.exit(-1)
          }
        } catch (var5: Exception) {
          log.error("Failed to notify of state change: {}", trans, var5)
        }
      }

      // a listener announced a later status while this one was sent out: keep that one
      if (announced == newStatus) {
        status = newStatus
      }
    }

    fun updateStatus(newStatus: LifecycleStatus) {
      updateStatus(newStatus, null)
    }

    fun isAlive(): Boolean {
      return status == LifecycleStatus.STARTING || status == LifecycleStatus.STARTED
    }

    fun isReady(): Boolean {
      return status == LifecycleStatus.STARTED
    }
  }
}
