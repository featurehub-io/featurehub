package io.featurehub.jersey

import io.featurehub.utils.ExecutorSupplier
import io.featurehub.utils.ExecutorUtil
import io.featurehub.utils.FallbackPropertyConfig
import io.opentelemetry.context.Context
import jakarta.inject.Inject
import org.glassfish.jersey.server.ManagedAsyncExecutor
import org.glassfish.jersey.spi.ThreadPoolExecutorProvider
import java.util.concurrent.*
import org.slf4j.LoggerFactory

/**
 * The pool @ManagedAsync requests (Edge's GET and PUT) run on. Jersey's default has no limit on threads, so a burst
 * of slow requests would create a thread for each one until the process runs out. This one has a fixed number of
 * threads and a bounded queue; once both are full, the request runs on the server thread that received it (so it is
 * slowed down, never refused).
 */
@ManagedAsyncExecutor
class ManagedAsyncThreadPoolExecutorProvider
  : ThreadPoolExecutorProvider("fh-jersey-managed-async") {
  private val executorSupplier: ExecutorSupplier = ExecutorUtil()

  private val maxThreads = positive("jersey.managed-async.max-threads", DEFAULT_MAX_THREADS)
  private val queueSize = positive("jersey.managed-async.queue-size", DEFAULT_QUEUE_SIZE)

  override fun getCorePoolSize(): Int = maxThreads

  override fun getMaximumPoolSize(): Int = maxThreads

  override fun getKeepAliveTime(): Long = KEEP_ALIVE_SECONDS

  override fun getWorkQueue(): BlockingQueue<Runnable> = LinkedBlockingQueue(queueSize)

  override fun getRejectedExecutionHandler(): RejectedExecutionHandler = ThreadPoolExecutor.CallerRunsPolicy()

  /**
   * This ensures the context is wrapped in OpenTelemetry and the context is passed along
   */
  override fun getExecutorService(): ExecutorService {
    return Context.taskWrapping(super.getExecutorService())
  }

  /**
   * this ensures the MDC is passed along with the request so we don't lose the logging
   */
  override fun createExecutor(
    corePoolSize: Int,
    maximumPoolSize: Int,
    keepAliveTime: Long,
    workQueue: BlockingQueue<Runnable>?,
    threadFactory: ThreadFactory?,
    handler: RejectedExecutionHandler?
  ): ThreadPoolExecutor {
    val executor = executorSupplier.executorService(corePoolSize, maximumPoolSize, keepAliveTime, TimeUnit.SECONDS,
      workQueue, threadFactory, handler)
    // the pool is fixed size, so let idle threads go rather than keep them all for ever
    if (keepAliveTime > 0) {
      executor.allowCoreThreadTimeOut(true)
    }
    return executor
  }

  companion object {
    const val DEFAULT_MAX_THREADS = 200
    const val DEFAULT_QUEUE_SIZE = 2000
    const val KEEP_ALIVE_SECONDS = 60L

    private val log = LoggerFactory.getLogger(ManagedAsyncThreadPoolExecutorProvider::class.java)

    /** a configured value, or the default if it is missing or not a positive whole number */
    @JvmStatic
    fun positive(name: String, default: Int): Int {
      val configured = FallbackPropertyConfig.getConfig(name)?.trim() ?: return default
      val value = configured.toIntOrNull()
      if (value == null || value < 1) {
        log.warn("{} is `{}`, which is not a positive whole number, so using {}", name, configured, default)
        return default
      }
      return value
    }
  }
}
