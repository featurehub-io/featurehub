package io.featurehub.edge.client;

import io.featurehub.dacha.model.PublishAction;
import io.featurehub.dacha.model.PublishFeatureValue;
import io.featurehub.edge.FeatureTransformer;
import io.featurehub.edge.KeyParts;
import io.featurehub.edge.bucket.BucketService;
import io.featurehub.edge.bucket.TimedBucket;
import io.featurehub.edge.bucket.TimedBucketSlot;
import io.featurehub.edge.features.ETagSplitter;
import io.featurehub.edge.features.EtagStructureHolder;
import io.featurehub.edge.features.FeatureRequestResponse;
import io.featurehub.edge.stats.StatRecorder;
import io.featurehub.edge.strategies.ClientContext;
import io.featurehub.jersey.config.CacheJsonMapper;
import io.featurehub.sse.model.FeatureState;
import io.featurehub.sse.model.SSEResultState;
import io.featurehub.sse.stats.model.EdgeHitResultType;
import io.featurehub.sse.stats.model.EdgeHitSourceType;
import io.prometheus.client.Gauge;
import io.prometheus.client.Histogram;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TimedBucketClientConnection implements ClientConnection {
  private static final Logger log = LoggerFactory.getLogger(TimedBucketClientConnection.class);
  @NotNull protected final EventOutputHolder output;
  @NotNull protected final KeyParts apiKey;
  // registered from request, listener and bucket timer threads, and closing can now come from Grizzly's own thread
  private final Map<UUID, EjectHandler> handlers = new ConcurrentHashMap<>();
  protected final String extraContext;
  protected volatile boolean allowExtendedProperties = false;
  @NotNull protected final BucketService bucketService;
  // Feature updates waiting to be written, oldest first. The update threads add to it and the listener thread sends the
  // initial features, so they meet here rather than on a lock: nothing is written to the client while a lock is held,
  // and one slow client never stalls a thread that is notifying a different one.
  //
  // - Nothing is taken off until initialFeaturesSent is set (after the initial features are written), so every update
  //   follows them.
  // - Only the thread that wins `draining` writes, and it takes updates off in order, so updates go out in the order
  //   they arrived and each exactly once. Any other thread just adds its update and returns.
  // - Once the connection has closed, updates are dropped rather than held for a client that will never read them.
  private final Queue<List<PublishFeatureValue>> pendingUpdates = new ConcurrentLinkedQueue<>();
  private final AtomicBoolean draining = new AtomicBoolean(false);
  private volatile boolean initialFeaturesSent = false;
  @NotNull protected final FeatureTransformer featureTransformer;
  @NotNull protected final ClientContext attributesForStrategy;
  @NotNull protected final StatRecorder statRecorder;
  @NotNull protected final EtagStructureHolder etags;
  @NotNull protected final UUID id;

  private static final Histogram connectionLengthHistogram =
      Histogram.build(
              "edge_conn_length_sse",
              "The length of time that the connection is open for SSE clients")
          .register();

  private static final Gauge sseGauge = Gauge.build("edge_sse_active_connections",
    "The number of active SSE connections").register();

  private final Histogram.Timer timer;
  private TimedBucket timedBucketSlot;

  public TimedBucketClientConnection(
      @NotNull EventOutputHolder output,
      @NotNull KeyParts apiKey,
      @NotNull FeatureTransformer featureTransformer,
      @NotNull StatRecorder statRecorder,
      @Nullable List<String> featureHubAttributes,
      @Nullable String etag,
      @Nullable String extraContext,
      @NotNull BucketService bucketService) {
    this.extraContext = extraContext;
    this.bucketService = bucketService;
    id = UUID.randomUUID();

    this.output = output;
    this.apiKey = apiKey;
    this.featureTransformer = featureTransformer;
    this.statRecorder = statRecorder;

    attributesForStrategy =
        ClientContext.decode(featureHubAttributes, Collections.singletonList(apiKey));

    // whether the etag (Last-Event-ID) should be honoured at all is decided before we get here (see
    // ETagSplitter.sseLastEventId), so if we have one we parse it
    etags = ETagSplitter.Companion.parseSseEtag(etag, List.of(apiKey), attributesForStrategy.makeEtag());

    timer = connectionLengthHistogram.startTimer();
    sseGauge.inc();
  }

  @Override
  public UUID connectionId() {
    return id;
  }

  @Override
  public boolean discovery() {
    if (!etags.getValidEtag()) {
      try {
        writeMessage(SSEResultState.ACK, SSEStatusMessage.status("discover"));
      } catch (IOException e) {
        return false;
      }
    }

    return true;
  }

  @Override
  public UUID getEnvironmentId() {
    return apiKey.getEnvironmentId();
  }

  @Override
  public String getApiKey() {
    return apiKey.getServiceKey();
  }

  @Override
  public KeyParts getKey() {
    return apiKey;
  }

  @Override
  public void heartbeat() {
    try {
      writeMessage(SSEResultState.ACK, "\"❤️\"");
    } catch (IOException ignored) {
      log.trace("connection dropped when attempting heartbeat");
      close(false);
    }
  }

  @Override
  public ClientContext getClientContext() {
    return attributesForStrategy;
  }

  @Override
  public void writeMessage(SSEResultState name, String data) throws IOException {
    writeMessage(name, null, data);
  }

  public void writeMessage(SSEResultState name, String etags, String data) throws IOException {
    if (!output.isClosed()) {
      try {
        output.write(name.toString(), MediaType.TEXT_PLAIN_TYPE, etags, data);
      } catch (IOException e) {
        // the client has gone away - an everyday event, not an error
        log.debug("failed to write connection", e);
        close(false);
      }
    } else {
      close(false);
    }
  }

  private final AtomicBoolean closed = new AtomicBoolean(false);

  private void notifyHandlersThatTheConnectionHasClosed() {
    // tell them we are shutting down even if they told us to shut them down. Each handler is removed as it is ejected
    // so one registered while we are closing is ejected exactly once, either here or by registerEjection. There are
    // only ever a couple, so this isn't worth the common pool a parallel stream would use
    new ArrayList<>(handlers.keySet()).forEach(id -> {
      EjectHandler handler = handlers.remove(id);
      if (handler != null) {
        handler.eject(this);
      }
    });
  }

  @Override
  public UUID registerEjection(EjectHandler handler) {
    UUID id = UUID.randomUUID();
    this.handlers.put(id, handler);

    // registered after we closed (e.g. the client went away while we were waiting on Dacha), so it would never be told
    if (closed.get() && handlers.remove(id) != null) {
      handler.eject(this);
    }

    return id;
  }

  @Override
  public void deregisterEjection(UUID id) {
    this.handlers.remove(id);
  }

  @Override
  public void close(boolean sayBye) {
    // close can be called from several places (the bucket timers, a failed write, the client disconnecting), only the
    // first one counts
    if (!closed.compareAndSet(false, true)) {
      return;
    }

    // nobody will read them now, and notifyFeature stops adding once closed is set
    pendingUpdates.clear();

    // This takes no lock, so the BYE below can be written while another thread is part way through writing feature
    // updates. That is safe: each write is one whole SSE event (the output serialises events), so they cannot
    // interleave inside one, and once the output is closed the other thread's next write sees it and stops.
    if (timer != null) {
      timer.observeDuration();
      sseGauge.dec();
    }
    // could have been closed by a failure earlier, it isn't ejected from the list
    if (!output.isClosed()) {
      if (sayBye) {
        try {
          writeMessage(SSEResultState.BYE, SSEStatusMessage.status("closed"));
        } catch (Exception e) {
          log.warn("Failed to close", e);
        }
      }
      try {
        output.close();
      } catch (Exception ignored) {
      }
    }

    notifyHandlersThatTheConnectionHasClosed();
  }

  @Override
  public void close() {
    close(true);
  }

  @Override
  public String getNamedCache() {
    return apiKey.getCacheName();
  }

  @Override
  public void failed(String reason) {
    try {
      writeMessage(SSEResultState.FAILURE, SSEStatusMessage.status(reason));
      statRecorder.recordHit(
          apiKey, EdgeHitResultType.FAILED_TO_PROCESS_REQUEST, EdgeHitSourceType.EVENTSOURCE);
      close(false);
    } catch (IOException e) {
      log.warn("Failed to fail client connection", e);
      close(false);
    }
  }

  @Override
  public void initResponse(FeatureRequestResponse edgeResponse) {
    try {
      try {
        switch (edgeResponse.getSuccess()) {
          case NO_SUCH_KEY_IN_CACHE:
            failed("Unrecognized API key. Please stop requesting.");
            break;
          case SUCCESS:
            final List<FeatureState> features = edgeResponse.getEnvironment().getFeatures();
            this.allowExtendedProperties = edgeResponse.getAllowExtendedData();
            writeMessage(
                SSEResultState.FEATURES,
                ETagSplitter.Companion.makeEtags(
                    etags, Collections.singletonList(edgeResponse.getEtag())),
                CacheJsonMapper.mapper.writeValueAsString(
                  features));

            statRecorder.recordHit(
                apiKey, EdgeHitResultType.SUCCESS, EdgeHitSourceType.EVENTSOURCE);

            initialFeaturesWritten();
            break;
          case NO_CHANGE:
            statRecorder.recordHit(
                apiKey, EdgeHitResultType.SUCCESS, EdgeHitSourceType.EVENTSOURCE);

            initialFeaturesWritten();
            break;
          case DACHA_NOT_READY:
            statRecorder.recordHit(apiKey, EdgeHitResultType.MISSED, EdgeHitSourceType.EVENTSOURCE);

            // move it to a random number of buckets ahead to get a kick-out
            bucketService.dachaIsUnavailable(this);
            break;
        }

      } catch (IOException iex) {
        // the initial features could not be serialised, so the client can never be brought up to date: close it,
        // which also drops any updates held for it
        statRecorder.recordHit(
            apiKey, EdgeHitResultType.FAILED_TO_WRITE_ON_INIT, EdgeHitSourceType.EVENTSOURCE);
        close(false);
      }
    } catch (Exception e) {
      failed("Could not write initial features");
    }
  }

  private void initialFeaturesWritten() {
    initialFeaturesSent = true;
    drainPendingUpdates();
  }

  // notify the client of a new feature (if they have received their features)
  @Override
  public void notifyFeature(List<PublishFeatureValue> features) {
    if (closed.get()) {
      return;
    }

    pendingUpdates.add(features);

    if (closed.get()) {
      // closed while we were adding: close() may already have cleared the queue, so don't leave this behind
      pendingUpdates.clear();
      return;
    }

    if (!initialFeaturesSent) {
      log.debug("holding feature update for client");
      return;
    }

    drainPendingUpdates();
  }

  private void drainPendingUpdates() {
    // loop because an update can be added after the writer finds the queue empty but before it lets go of `draining`,
    // when the thread that added it has already given up on writing it
    while (!pendingUpdates.isEmpty() && draining.compareAndSet(false, true)) {
      try {
        List<PublishFeatureValue> features;
        while ((features = pendingUpdates.poll()) != null) {
          if (!closed.get()) {
            writeFeatures(features);
          }
        }
      } finally {
        draining.set(false);
      }
    }
  }

  private void writeFeatures(List<PublishFeatureValue> features) {
    for (PublishFeatureValue rf : features) {
      try {
        String data =
            CacheJsonMapper.mapper.writeValueAsString(
                featureTransformer.transform(rf.getFeature(), attributesForStrategy, allowExtendedProperties));
        // if it was a DELETE or it was being triggered as a retired feature
        if (rf.getAction() == PublishAction.DELETE
            || (rf.getFeature().getValue() != null
                && rf.getFeature().getValue().getRetired() == Boolean.TRUE)) {
          writeMessage(SSEResultState.DELETE_FEATURE, data);
        } else {
          writeMessage(SSEResultState.FEATURE, data);
        }
      } catch (IOException e) {
        log.debug("Failed to write feature", e);
        close(false);
      }
    }
  }

  @Override
  public EtagStructureHolder etags() {
    return etags;
  }

  @Override
  public void setTimedBucketSlot(TimedBucket timedBucket) {
    this.timedBucketSlot = timedBucket;
  }

  @Override
  public TimedBucketSlot getTimedBucketSlot() {
    return this.timedBucketSlot;
  }
}
