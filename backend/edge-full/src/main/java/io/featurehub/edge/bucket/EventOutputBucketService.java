package io.featurehub.edge.bucket;

import cd.connect.app.config.ConfigKey;
import cd.connect.app.config.DeclaredConfigResolver;
import io.featurehub.edge.client.ClientConnection;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * this service manages the allocation of incoming connections to a timeslot and the regular kicking
 * off of connections across that time period. It defaults to cycle clients every 30 seconds but
 * this can be configured in system properties.
 */
@Singleton
public class EventOutputBucketService implements BucketService {
  private static final Logger log = LoggerFactory.getLogger(EventOutputBucketService.class);
  // package-private (here and below) so the specs can see them
  final Map<Integer, TimedBucket> discardTimerBuckets = new ConcurrentHashMap<>();
  final Map<Integer, TimedBucket> heartbeatTimerBuckets = new ConcurrentHashMap<>();
  // slot -> connections waiting for Dacha. A slot is only ever added to (compute) or taken whole (remove) atomically,
  // so a connection added from a request thread while the timer takes the slot is never lost
  private final Map<Integer, Queue<ClientConnection>> dachaNotReadyConnections = new ConcurrentHashMap<>();
  // moved on by the timer thread, read by request threads putting connections in buckets
  volatile int dropConnectionTimer;
  volatile int heartbeatConnectionTimer;
  volatile int delaySlotTimer;

  @ConfigKey("maxSlots")
  protected Integer maxSlots = -1;

  @ConfigKey("edge.dacha.delay-slots")
  protected Integer delaySlots = 10;

  // if > 0 then we will drop the connection automatically after this period, used ot be dropAfterSeconds
  @ConfigKey("edge.sse.drop-after-seconds")
  protected Integer dropAfterSeconds = 30;

  // if zero, then no heartbeat
  @ConfigKey("edge.sse.heartbeat-period")
  protected Integer heartbeatAfterSeconds = 0;

  @ConfigKey("edge.dacha.response-timeout")
  protected Integer namedCacheTimeout = 2000; // milliseconds to wait for dacha to response

  // closing and heartbeating write to clients and can be slow, so they run here rather than on the timer's thread
  @ConfigKey("edge.sse.bucket-worker-threads")
  protected Integer bucketWorkerThreads = 4;

  protected ExecutorService bucketWorkers;
  protected ScheduledExecutorService secondTimer;

  public EventOutputBucketService() {
    DeclaredConfigResolver.resolve(this);

    if (maxSlots > 0 && dropAfterSeconds != 30) {
      dropAfterSeconds = maxSlots;
    }

    if (dropAfterSeconds > 0 && namedCacheTimeout / 1000 > dropAfterSeconds) {
      throw new RuntimeException(
          "You cannot wait for longer than the connection will be open. Please increase your "
              + "edge.sse.drop-after-seconds or decrease your edge.dacha.response-timeout millisecond value.");
    }

    if (dropAfterSeconds > 0) {
      dropConnectionTimer = dropAfterSeconds - 1;
    }

    if (heartbeatAfterSeconds > 0) {
      heartbeatConnectionTimer = heartbeatAfterSeconds - 1;
    }

    delaySlotTimer = delaySlots - 1;

    bucketWorkers = Executors.newFixedThreadPool(Math.max(1, bucketWorkerThreads), daemonThreads("sse-bucket-worker"));

    startTimer();
  }

  /**
   * Ticks every second. A java.util.Timer thread dies for good on the first exception a task throws, which stopped all
   * kickouts and heartbeats and leaked every connection from then on: so each step of a tick catches everything, and
   * a ScheduledExecutorService runs it (which would otherwise also stop rescheduling on an exception).
   *
   * <p>A fixed delay rather than a fixed rate: after a slow tick a fixed rate runs the missed ticks back to back, and as
   * each tick moves the slot counters on, that would cut short the kickout window of the connections in those slots.
   */
  protected void startTimer() {
    secondTimer = Executors.newSingleThreadScheduledExecutor(daemonThreads("countdown-to-kickoff"));

    secondTimer.scheduleWithFixedDelay(this::tick, 0, 1, TimeUnit.SECONDS);
  }

  private static ThreadFactory daemonThreads(String name) {
    AtomicInteger count = new AtomicInteger();

    return r -> {
      Thread t = new Thread(r, name + "-" + count.incrementAndGet());
      t.setDaemon(true);
      return t;
    };
  }

  @PreDestroy
  public void shutdown() {
    if (secondTimer != null) {
      secondTimer.shutdownNow();
    }

    bucketWorkers.shutdownNow();
  }

  void tick() {
    // we are kicking people off? if so, kick them off first
    if (dropAfterSeconds > 0) {
      safely("kickout", this::kickout);
    }

    // are we heartbeating? if so, check them too
    if (heartbeatAfterSeconds > 0) {
      safely("heartbeat", this::heartbeatRemainingConnections);
    }

    safely("dacha-not-ready kickout", this::delaySlotKickout);
  }

  // Deliberately catches Throwable, Errors included: this is the loop that keeps every SSE connection alive and
  // eventually closes it, so it must outlive anything a single step throws. Each failure is logged.
  private void safely(String step, Runnable runnable) {
    try {
      runnable.run();
    } catch (Throwable t) {
      log.error("edge: SSE {} failed, it will run again next second", step, t);
    }
  }

  /**
   * every second, we check if there are connections who couldn't
   */
  void delaySlotKickout() {
    final Queue<ClientConnection> conns = dachaNotReadyConnections.remove(delaySlotTimer);

    if (conns != null) {
      for (ClientConnection c : conns) {
        bucketWorkers.execute(() -> {
          try {
            c.close();
          } catch (Exception e) {
            log.trace("Failed to kick out connection waiting on dacha", e);
          }
        });
      }
    }

    delaySlotTimer --;

    if (delaySlotTimer < 0) {
      delaySlotTimer = delaySlots -1;
    }
  }

  void heartbeatRemainingConnections() {
    heartbeatConnectionTimer --;

    if (heartbeatConnectionTimer < 0) {
      heartbeatConnectionTimer = heartbeatAfterSeconds - 1;
    }

    // in this case, we are going to write something and see if they are still there
    // if we get a connection error, it will automatically
    TimedBucket bucketToCheck = heartbeatTimerBuckets.get(heartbeatConnectionTimer);

    if (bucketToCheck != null) {
      bucketToCheck.ensureConnectionsInBucketAreActive();
    }
  }

  // every second, we clear out the buckets going down the list
  void kickout() {
    dropConnectionTimer--;

    if (dropConnectionTimer < 0) {
      dropConnectionTimer = dropAfterSeconds - 1;
    }

    // traditional behaviour, kick them off
    TimedBucket timedBucketClientConnections = discardTimerBuckets.remove(dropConnectionTimer);

    if (timedBucketClientConnections != null) {
      log.debug("expiring slice {} has {} connections", dropConnectionTimer,
        timedBucketClientConnections.numConnections());
      timedBucketClientConnections.expireConnections();
    }
  }

  // adds the new connection to the bucket
  public void putInBucket(ClientConnection b) {
    if (dropAfterSeconds > 0) {
      // The timer can take and expire the bucket between us finding it and adding to it; the bucket then refuses the
      // connection. The timer removes a bucket from the map before expiring it, so the next attempt gets a new one
      // (removing it here as well just guarantees that).
      while (true) {
        int slot = dropConnectionTimer;
        log.trace("Adding client connection at {}", slot);
        TimedBucket bucket = discardTimerBuckets
          .computeIfAbsent(slot, k -> new TimedBucket(TimerBucketPurpose.DROP_CONNECTIONS, k, bucketWorkers));

        if (bucket.addConnection(b)) {
          break;
        }

        discardTimerBuckets.remove(slot, bucket);
      }
    }

    if (heartbeatAfterSeconds > 0) {
      // heartbeat buckets are never expired, so they always take the connection
      int slot = heartbeatConnectionTimer;
      log.trace("Adding to heartbeat timer {}", slot);
      heartbeatTimerBuckets
        .computeIfAbsent(slot, k -> new TimedBucket(TimerBucketPurpose.HEARTBEAT, k, bucketWorkers))
        .addConnection(b);
    }
  }

  public void dachaIsUnavailable(ClientConnection b) {
    int newSlot = (int) (Math.random() * delaySlots);

    dachaNotReadyConnections.compute(newSlot, (k, conns) -> {
      Queue<ClientConnection> slot = conns == null ? new ConcurrentLinkedQueue<>() : conns;
      slot.add(b);
      return slot;
    });
  }
}
