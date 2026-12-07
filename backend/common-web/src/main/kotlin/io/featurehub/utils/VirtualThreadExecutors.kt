package io.featurehub.utils

import org.apache.logging.log4j.ThreadContext
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

object VirtualThreadExecutors {
  /**
   * An executor that runs each task on a new virtual thread named [namePrefix] followed by a number. Each task gets the
   * MDC of the code that submitted it, and a task that fails (including one submitted with submit(), whose failure
   * would otherwise only be seen by whoever calls get() on its Future) is logged, as ExecutorUtil's pools do.
   */
  @JvmStatic
  fun perTask(namePrefix: String): ExecutorService {
    return MdcLoggingExecutor(Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name(namePrefix, 0).factory()))
  }
}

internal class MdcLoggingExecutor(private val delegate: ExecutorService) : AbstractExecutorService() {
  private val log: Logger = LoggerFactory.getLogger(MdcLoggingExecutor::class.java)

  // submit, invokeAll and invokeAny all come through execute()
  override fun execute(command: Runnable) {
    val mdc: Map<String, String> = MDC.getCopyOfContextMap() ?: emptyMap()

    delegate.execute {
      MDC.setContextMap(mdc)
      var failure: Throwable? = null

      try {
        command.run()
      } catch (t: Throwable) {
        failure = t
        throw t
      } finally {
        if (failure == null && command is Future<*> && command.isDone) {
          try {
            command.get()
          } catch (ce: CancellationException) {
            // someone cancelled it on purpose (e.g. the client went away), so it isn't a failure
            log.debug("Thread execution cancelled")
          } catch (ee: ExecutionException) {
            failure = ee.cause
          } catch (ie: InterruptedException) {
            Thread.currentThread().interrupt()
          }
        }

        failure?.let { log.error("Thread execution failed", it) }

        // the thread ends with the task, but clear them so nothing relies on that
        MDC.clear()
        ThreadContext.clearAll()
      }
    }
  }

  override fun shutdown() = delegate.shutdown()
  override fun shutdownNow(): MutableList<Runnable> = delegate.shutdownNow()
  override fun isShutdown(): Boolean = delegate.isShutdown
  override fun isTerminated(): Boolean = delegate.isTerminated
  override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = delegate.awaitTermination(timeout, unit)
}
