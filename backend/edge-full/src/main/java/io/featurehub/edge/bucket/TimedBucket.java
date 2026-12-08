package io.featurehub.edge.bucket;

import io.featurehub.edge.client.ClientConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * A segment of a time sequence that gathers all of the clients that connected in that time
 * sequence together. This allows them to all be kicked off at the same time as well.
 *
 * <p>Connections are added from request threads while the bucket timer expires the bucket. Adding and expiring both
 * hold {@link #lock} only for the moment they touch the map, so a connection is either in the map that gets expired
 * or is refused (addConnection returns false) and put in a newer bucket: it can no longer be added to a map the
 * timer has already taken, where nothing would ever expire, heartbeat or count it. An expired bucket stays expired,
 * as the bucket service has already dropped it.
 *
 * <p>Closing and heartbeating write to clients, which can be slow, so they run on {@code workers} rather than on the
 * bucket timer's thread.
 */
public class TimedBucket implements TimedBucketSlot {
  private static final Logger log = LoggerFactory.getLogger(TimedBucket.class);
  private final Object lock = new Object();
  // guarded by lock for adding and expiring; volatile so counting and heartbeating can read it without the lock
  private volatile Map<UUID, ClientConnection> timedConnections = new ConcurrentHashMap<>();
  private boolean expired = false; // guarded by lock
  // connection id, ejection handler id
  private final Map<UUID, UUID> ejectionHandlers = new ConcurrentHashMap<>();
  private final TimerBucketPurpose timerBucketPurpose;
  private final int timerSlice;
  private final Executor workers;

  public TimedBucket(TimerBucketPurpose timerBucketPurpose, int timerSlice, Executor workers) {
    this.timerBucketPurpose = timerBucketPurpose;
    this.timerSlice = timerSlice;
    this.workers = workers;
  }

  @Override
  public boolean addConnection(ClientConnection conn) {
    synchronized (lock) {
      if (expired) {
        return false;
      }

      timedConnections.put(conn.connectionId(), conn);
    }

    // make sure we don't try and reclose a closed connection, helps release memory. If it closed before we got here,
    // registerEjection ejects it straight away. Once the bucket has expired this removes from the new, empty map,
    // which does nothing.
    UUID ejectionId = conn.registerEjection(client -> {
      int count = timedConnections.size();
      timedConnections.remove(client.connectionId());
      log.trace("removed connection {} was {} now {}", timerBucketPurpose, count, timedConnections.size());
    });

    conn.setTimedBucketSlot(this);

    ejectionHandlers.put(conn.connectionId(), ejectionId);

    return true;
  }

  @Override
  public void swapConnection(ClientConnection conn, TimedBucket newBucket) {
    timedConnections.remove(conn.connectionId());
    conn.deregisterEjection(ejectionHandlers.get(conn.connectionId()));
    newBucket.addConnection(conn);
  }

  @Override
  public Object numConnections() {
    return timedConnections.size();
  }

  /**
   * Expire every connection in the bucket. From then on the bucket refuses new connections. The connections are closed
   * on the worker pool, so a slow client doesn't hold up the timer.
   */
  public void expireConnections() {
    final Map<UUID, ClientConnection> conns;

    synchronized (lock) {
      expired = true;
      conns = timedConnections;
      timedConnections = new ConcurrentHashMap<>();
    }

    if (!conns.isEmpty()) {
      log.trace("kickout: {}: {}", timerSlice, conns.size());

      for (ClientConnection c : conns.values()) {
        workers.execute(() -> {
          try {
            c.close();
          } catch (Exception e) {
            log.trace("Failed to kick out connection", e);
          }
        });
      }
    }
  }

  public void ensureConnectionsInBucketAreActive() {
    if (!timedConnections.isEmpty()) {
      log.trace("heartbeat checking -> position {}, number of connections {}", timerSlice, timedConnections.size());

      for (ClientConnection c : new ArrayList<>(timedConnections.values())) {
        workers.execute(() -> {
          try {
            c.heartbeat();
          } catch (Exception e) {
            log.trace("heartbeat failed", e);
          }
        });
      }
    }
  }
}
