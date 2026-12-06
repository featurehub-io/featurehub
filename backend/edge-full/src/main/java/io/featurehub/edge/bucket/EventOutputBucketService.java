package io.featurehub.edge.bucket;

import cd.connect.app.config.ConfigKey;
import cd.connect.app.config.DeclaredConfigResolver;
import io.featurehub.edge.client.ClientConnection;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;

/**
 * this service manages the allocation of incoming connections to a timeslot and the regular kicking
 * off of connections across that time period. It defaults to cycle clients every 30 seconds but
 * this can be configured in system properties.
 */
@Singleton
public class EventOutputBucketService implements BucketService {
  private static final Logger log = LoggerFactory.getLogger(EventOutputBucketService.class);
  private final Map<Integer, TimedBucket> discardTimerBuckets = new ConcurrentHashMap<>();
  private final Map<Integer, TimedBucket> heartbeatTimerBuckets = new ConcurrentHashMap<>();
  // slot -> connections waiting for Dacha. A slot is only ever added to (compute) or taken whole (remove) atomically,
  // so a connection added from a request thread while the timer takes the slot is never lost
  private final Map<Integer, Queue<ClientConnection>> dachaNotReadyConnections = new ConcurrentHashMap<>();
  // moved on by the timer thread, read by request threads putting connections in buckets
  private volatile int dropConnectionTimer;
  private volatile int heartbeatConnectionTimer;
  private volatile int delaySlotTimer;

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

    startTimer();
  }

  /**
   * Ticks every second. A java.util.Timer thread dies for good on the first exception a task throws, which stopped all
   * kickouts and heartbeats and leaked every connection from then on: so each step of a tick catches everything, and
   * a ScheduledExecutorService runs it (which would otherwise also stop rescheduling on an exception).
   */
  protected void startTimer() {
    ScheduledExecutorService secondTimer = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "countdown-to-kickoff");
      t.setDaemon(true);
      return t;
    });

    secondTimer.scheduleAtFixedRate(this::tick, 0, 1, TimeUnit.SECONDS);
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

    if (conns != null && !conns.isEmpty()) {
      conns.parallelStream().forEach(c -> {
        try {
          c.close();
        } catch (Exception e) {
          log.trace("Failed to kick out connection waiting on dacha", e);
        }
      });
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
      log.trace("Adding client connection at {}", dropConnectionTimer);
      discardTimerBuckets
        .computeIfAbsent(dropConnectionTimer, k -> new TimedBucket(TimerBucketPurpose.DROP_CONNECTIONS, dropConnectionTimer))
        .addConnection(b);
    }

    if (heartbeatAfterSeconds > 0) {
      log.trace("Adding to heartbeat timer {}", heartbeatConnectionTimer);
      heartbeatTimerBuckets.computeIfAbsent(heartbeatConnectionTimer, k -> new TimedBucket(TimerBucketPurpose.HEARTBEAT,
          heartbeatConnectionTimer))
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
