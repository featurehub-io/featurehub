package io.featurehub.publish

import io.cloudevents.CloudEvent
import io.featurehub.events.EventingConnection
import io.featurehub.events.nats.NatsCloudEventQueueListener
import io.featurehub.events.nats.NatsCloudEventTopicListener
import io.featurehub.events.nats.NatsCloudEventsPublisher
import io.featurehub.utils.FallbackPropertyConfig
import io.nats.client.Connection
import io.nats.client.ConnectionListener
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.IOException

class NATSConnectionSource : NATSSource, EventingConnection {
  private val handlers: MutableList<(event: EventingConnection.ConnectionStatus) -> Unit> = mutableListOf()
  private val log: Logger = LoggerFactory.getLogger(NATSConnectionSource::class.java)

  var natsServers: List<String> = FallbackPropertyConfig.getConfig("nats.urls", "nats://localhost:4222")
    .split(",").map { s -> s.trim() }
  private val natsConnection: Connection

  init {
    val options = io.nats.client.Options.Builder()
      .errorListener(NATSErrorListener())
      .connectionListener { conn, e ->
        log.info("NATS connection status {}, discovered servers {}, event {}", conn.status, conn.servers, e)

        statusFor(e)?.let { notifyHandlers(it) }
      }
      .servers(natsServers.toTypedArray()).build()

    natsConnection = try {
      val conn = io.nats.client.Nats.connect(options)
      conn
    } catch (e: IOException) {
      // should fail if we can't connect
      throw RuntimeException(e)
    } catch (e: InterruptedException) {
      throw RuntimeException(e)
    }

  }

  private fun notifyHandlers(connected: EventingConnection.ConnectionStatus) {
    handlers.forEach { it(connected) }
  }

  override val connection: Connection
    get() = natsConnection

  override fun createTopicListener(subject: String, handler: (event: CloudEvent) -> Unit): NatsCloudEventTopicListener {
    return NatsCloudEventTopicListener(this, subject, handler)
  }

  override fun createQueueListener(
    subject: String,
    queue: String,
    handler: (event: CloudEvent) -> Unit
  ): NatsCloudEventQueueListener {
    return NatsCloudEventQueueListener(this, subject, queue, handler)
  }

  override fun createPublisher(subject: String): NatsCloudEventsPublisher {
    return NatsCloudEventsPublisher(this, subject)
  }

  override fun registerForConnectionEvents(handler: (event: EventingConnection.ConnectionStatus) -> Unit) {
    this.handlers.add(handler)
  }

  companion object {
    /**
     * What a NATS connection event means for the connection, or null if it doesn't change it. Only losing the
     * connection is a disconnect: DISCOVERED_SERVERS and LAME_DUCK (a server about to go away, which the client then
     * reconnects around) leave it usable, and treating them as a disconnect makes Dacha2 throw away its whole cache
     * on routine NATS cluster changes.
     */
    @JvmStatic
    fun statusFor(event: ConnectionListener.Events?): EventingConnection.ConnectionStatus? {
      return when (event) {
        ConnectionListener.Events.CONNECTED, ConnectionListener.Events.RECONNECTED,
        ConnectionListener.Events.RESUBSCRIBED -> EventingConnection.ConnectionStatus.CONNECTED
        ConnectionListener.Events.DISCONNECTED, ConnectionListener.Events.CLOSED ->
          EventingConnection.ConnectionStatus.DISCONNECTED
        else -> null
      }
    }
  }

  override fun status(): EventingConnection.ConnectionStatus {
    return if (connection.status == Connection.Status.CONNECTED) EventingConnection.ConnectionStatus.CONNECTED else EventingConnection.ConnectionStatus.DISCONNECTED
  }
}
