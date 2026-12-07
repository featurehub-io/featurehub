package io.featurehub.jersey

import io.featurehub.utils.VirtualThreadExecutors
import io.opentelemetry.context.Context
import org.glassfish.jersey.server.ManagedAsyncExecutor
import org.glassfish.jersey.spi.ExecutorServiceProvider
import java.util.concurrent.ExecutorService

/**
 * Runs Jersey's managed async work (suspended resources such as edge's GET and SSE, which block until Dacha answers)
 * on a virtual thread per task. Jersey's default for this is an unbounded pool of platform threads, which under load
 * held one platform thread per waiting request.
 *
 * The OpenTelemetry context and the MDC are passed along to each task.
 */
@ManagedAsyncExecutor
class ManagedAsyncVirtualThreadExecutorProvider : ExecutorServiceProvider {
  private val executor: ExecutorService by lazy {
    Context.taskWrapping(VirtualThreadExecutors.perTask("fh-jersey-managed-async-"))
  }

  override fun getExecutorService(): ExecutorService = executor

  override fun dispose(executorService: ExecutorService?) {
    executorService?.shutdown()
  }
}
