package io.featurehub.edge.client

import org.glassfish.grizzly.CloseListener
import org.glassfish.grizzly.Closeable
import org.glassfish.grizzly.Connection
import org.glassfish.grizzly.ICloseType
import org.glassfish.grizzly.IOEvent
import org.glassfish.grizzly.http.Protocol
import org.glassfish.grizzly.http.server.Request
import io.featurehub.utils.FallbackPropertyConfig
import org.glassfish.jersey.internal.inject.InjectionManager
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Closes our side of an SSE stream as soon as the client disconnects.
 *
 * While a response is suspended Grizzly stops reading from its connection, so a client that goes away isn't noticed:
 * the socket sits in CLOSE_WAIT and the connection holds its memory until a write fails, and the failure only reaches
 * us through Jersey's EventOutput a couple of writes later. Turning reading back on lets Grizzly see the end of the
 * stream and close the connection, and the close listener then closes the client connection.
 */
interface ClientDisconnectWatcher {
  /**
   * Watch the connection of the request currently being processed. Call it from the resource method's thread.
   */
  fun watch(client: ClientConnection)
}

class GrizzlyClientDisconnectWatcher @JvmOverloads constructor(
  private val injectionManager: InjectionManager,
  private val closeExecutor: ExecutorService = sharedCloseExecutor
) : ClientDisconnectWatcher {
  override fun watch(client: ClientConnection) {
    val request = currentRequest() ?: return
    val connection: Connection<*> = request.context?.connection ?: return

    val listener = CloseListener<Closeable, ICloseType> { _, _ ->
      // this is Grizzly's selector thread, so don't do our closing work on it. A pool of our own rather than the
      // common pool: a mass disconnect queues here rather than starving everything else that uses the common pool
      closeExecutor.execute {
        try {
          client.close(false)
        } catch (e: Exception) {
          log.warn("failed to close connection for environment {} after the client went away", client.environmentId, e)
        }
      }
    }

    // add the listener before registering its removal: if the client has already closed (e.g. a fast NO_SUCH_KEY
    // answer), registerEjection removes it straight away, and it must already be there to be removed
    connection.addCloseListener(listener)

    // once our side closes (timed drop, failed write, etc) we no longer need telling, and must not hold onto the client
    // if the connection is reused
    client.registerEjection { connection.removeCloseListener(listener) }

    // an HTTP/2 connection is shared by many streams and already being read; turning reading on for an HTTP/1.x
    // connection only lets Grizzly see the client closing, as SSE clients send nothing more on it
    if (request.protocol != Protocol.HTTP_2_0) {
      connection.enableIOEvent(IOEvent.READ)
    }
  }

  private fun currentRequest(): Request? {
    return try {
      injectionManager.getInstance(Request::class.java)
    } catch (e: Exception) {
      log.trace("not running in Grizzly, unable to watch for client disconnects", e)
      null
    }
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(GrizzlyClientDisconnectWatcher::class.java)

    private val sharedCloseExecutor: ExecutorService by lazy {
      val count = AtomicInteger()
      Executors.newFixedThreadPool(
        FallbackPropertyConfig.getConfig("edge.sse.disconnect-pool-size", "4").trim().toIntOrNull()?.coerceAtLeast(1) ?: 4
      ) { r ->
        Thread(r, "edge-sse-disconnect-${count.incrementAndGet()}").apply { isDaemon = true }
      }
    }
  }
}
