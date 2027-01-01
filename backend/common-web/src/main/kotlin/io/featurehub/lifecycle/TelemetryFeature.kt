package io.featurehub.lifecycle

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import cd.connect.jersey.common.LoggingConfiguration
import io.featurehub.jersey.config.CommonConfiguration
import io.featurehub.rest.Info
import io.featurehub.utils.FallbackPropertyConfig
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.api.baggage.Baggage
import io.opentelemetry.api.baggage.BaggageEntry
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.Tracer
import io.opentelemetry.context.Context
import io.opentelemetry.context.Scope
import io.opentelemetry.context.propagation.TextMapGetter
import io.opentelemetry.context.propagation.TextMapSetter
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import jakarta.ws.rs.client.Client
import jakarta.ws.rs.client.ClientBuilder
import jakarta.ws.rs.client.ClientRequestContext
import jakarta.ws.rs.client.ClientResponseContext
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.hk2.api.IterableProvider
import org.glassfish.hk2.api.ServiceLocator
import org.glassfish.jersey.client.spi.PostInvocationInterceptor
import org.glassfish.jersey.client.spi.PreInvocationInterceptor
import org.glassfish.jersey.internal.inject.AbstractBinder
import org.glassfish.jersey.server.ContainerRequest
import org.glassfish.jersey.server.monitoring.ApplicationEvent
import org.glassfish.jersey.server.monitoring.ApplicationEventListener
import org.glassfish.jersey.server.monitoring.RequestEvent
import org.glassfish.jersey.server.monitoring.RequestEventListener
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.*

/**
 * Baggage that is only known once a request is being handled, such as who is calling. It is added to the context
 * the request's telemetry listener made current, so it reaches the logs (MDC) and anything sent on (HTTP calls,
 * cloud events) for the rest of the request, and goes when that context does.
 *
 * Making a context current here instead would open a second scope on the request thread, closed out of order with
 * the listener's own: that leaves a stale context on the thread for its next request.
 */
object RequestBaggage {
  private const val PROPERTY = "io.featurehub.lifecycle.request-baggage"

  internal interface Sink {
    fun add(key: String, value: String)
  }

  /**
   * Adds the baggage to the request's context. Called before the telemetry listener has seen the request (listeners
   * run in no set order), it is held until the listener makes the request's context current. Without telemetry it is
   * dropped.
   */
  @JvmStatic
  fun add(request: ContainerRequestContext, key: String, value: String) {
    when (val held = request.getProperty(PROPERTY)) {
      is Sink -> held.add(key, value)
      is PendingBaggage -> held.entries[key] = value
      else -> request.setProperty(PROPERTY, PendingBaggage().also { it.entries[key] = value })
    }
  }

  /** from now on baggage for this request goes to [sink]; gives back any that came before it */
  internal fun attach(request: ContainerRequestContext, sink: Sink): Map<String, String> {
    val pending = request.getProperty(PROPERTY) as? PendingBaggage
    request.setProperty(PROPERTY, sink)
    return pending?.entries ?: emptyMap()
  }

  private class PendingBaggage {
    val entries = linkedMapOf<String, String>()
  }
}

/**
 * use this if you wish to inject arbitrary stuff into the header.
 */
interface WebBaggageSource {
  fun sourceBaggage(carrier: ContainerRequestContext): List<Pair<String,String>>

  /**
   * Baggage keys this source is the only authority for: a value a caller sends for one is dropped rather than
   * trusted, even if the key is a valid baggage header.
   */
  fun ownedKeys(): Set<String> = setOf()
}

class JaxRsContainerRequestMap(private val validBaggageHeaders: List<String>, private val baggageSources: List<WebBaggageSource>) : TextMapGetter<ContainerRequestContext> {
  private val acceptedBaggageHeaders = validBaggageHeaders - baggageSources.flatMap { it.ownedKeys() }.map { it.lowercase() }.toSet()

  override fun keys(carrier: ContainerRequestContext): MutableIterable<String> {
    return carrier.headers.keys
  }

  override fun get(carrier: ContainerRequestContext?, key: String): String? {
    val result = carrier?.getHeaderString(key)
    result?.let { res ->
      if (key.equals("baggage", ignoreCase = true)) {
        val baggage = baggageSources.map { bs -> bs.sourceBaggage(carrier).map {
          String.format("%s=%s", it.first, URLEncoder.encode(it.second, StandardCharsets.UTF_8 )) } }.flatten().toMutableList()

        baggage.addAll(res
          .split(",")
          .filter {
            val parts = it.split("=")
            parts.size == 2 && acceptedBaggageHeaders.contains(parts[0].lowercase())
          })

        return baggage.joinToString(",")
      }
    }
    return result
  }
}

class JaxRsClientRequestMap : TextMapSetter<ClientRequestContext> {
  override fun set(carrier: ClientRequestContext?, key: String, value: String) {
    carrier?.headers?.putSingle(key, value)
  }
}

// this is only for calling OUT
@Singleton
class TelemetryInvocationInterceptor @Inject constructor(
  private val openTelemetry: OpenTelemetry,
  private val tracer: Tracer
) : PreInvocationInterceptor, PostInvocationInterceptor {
  private val injector = JaxRsClientRequestMap()

  /*
   * The span name and attributes never include the path or query: there is no template for an outgoing call, and
   * the path can hold secrets (Dacha's API has the service account's key in it, a Slack webhook URL is itself the
   * secret), which would otherwise be sent to the tracing backend.
   */
  override fun beforeRequest(request: ClientRequestContext) {
    val span = tracer.spanBuilder(clientSpanName(request.method, request.uri)).setSpanKind(SpanKind.CLIENT).startSpan()
    val scope = span.makeCurrent()

    openTelemetry.propagators.textMapPropagator.inject(Context.current(), request, injector)

    span.setAttribute("HTTP_METHOD", request.method)
    span.setAttribute("HTTP_SCHEME", request.uri.scheme)
    clientHost(request.uri)?.let { span.setAttribute("HTTP_HOST", it) }

    request.setProperty("span", span)
    request.setProperty("scope", scope)
  }

  override fun afterRequest(request: ClientRequestContext, response: ClientResponseContext) {
    close(request)
  }

  private fun close(request: ClientRequestContext) {
    (request.getProperty("span") as Span).end()
    (request.getProperty("scope") as Scope).close()
  }

  override fun onException(
    request: ClientRequestContext,
    exceptionContext: PostInvocationInterceptor.ExceptionContext
  ) {
    (request.getProperty("span") as Span).setStatus(StatusCode.ERROR)
    close(request)
  }

  companion object {
    @JvmStatic
    fun clientSpanName(method: String, uri: java.net.URI): String {
      val host = clientHost(uri)
      return if (host == null) method else "$method $host"
    }

    /**
     * The host a request goes to. URI.getHost() is null for names that aren't valid RFC 2396 hosts, such as
     * docker/compose service names with an underscore (featurehub_dacha2), so then it is taken from the authority,
     * without any user info or port.
     */
    @JvmStatic
    fun clientHost(uri: java.net.URI): String? {
      uri.host?.let { return it }

      val authority = uri.rawAuthority?.substringAfterLast('@') ?: return null
      val host = if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
      return host.ifEmpty { null }
    }
  }
}

@Singleton
class TelemetryApplicationEventListener @Inject constructor(
  private val openTelemetry: OpenTelemetry,
  private val tracer: Tracer,
  baggageSources: IterableProvider<WebBaggageSource>
) : ApplicationEventListener {
  private val extractor: JaxRsContainerRequestMap

  init {
    val baggageHeaders = FallbackPropertyConfig.getConfig("opentelemetry.valid-baggage-headers", "")
          .split(",").filter { it.trim().isNotEmpty() }.map { it.trim().lowercase() }.toMutableList()
    baggageHeaders.addAll(listOf("x-fh-reqid", "x-fh-uid"))
    extractor = JaxRsContainerRequestMap(baggageHeaders, baggageSources.toList())
  }

  override fun onEvent(event: ApplicationEvent?) {
  }

  override fun onRequest(requestEvent: RequestEvent): RequestEventListener {
    // a request on this thread never sees what an earlier one left in the MDC (see TelemetryRequestEventListener)
    MDC.clear()
    return TelemetryRequestEventListener(openTelemetry, tracer, extractor)
  }

  internal class TelemetryRequestEventListener(
    private val openTelemetry: OpenTelemetry,
    private val tracer: Tracer,
    private val extractor: JaxRsContainerRequestMap
  ) : RequestEventListener, RequestBaggage.Sink {
    private val log: Logger = LoggerFactory.getLogger(TelemetryRequestEventListener::class.java)

    var span: Span? = null
    var scope: Scope? = null
    // the context [scope] made current
    private var context: Context? = null

    /*
     * The context is made current (and the baggage put in the MDC) on the request thread when the request is matched.
     * For an async resource, FINISHED happens on another thread (the one that resumed the response), so the scope is
     * closed when the resource method returns instead, which is always on the request thread: closing it on another
     * thread leaves this request's context current on the request thread, and the next request there inherited its
     * baggage. The MDC is cleared on FINISHED (so response logging still has it) and again when a request starts.
     */
    override fun onEvent(event: RequestEvent) {
      if (event.type == RequestEvent.Type.REQUEST_MATCHED) {
        processRequest(event.containerRequest)
      } else if (event.type == RequestEvent.Type.ON_EXCEPTION) {
        log.warn("Exception URI {}", event.containerRequest.requestUri)
        span?.setStatus(StatusCode.ERROR)
      } else if (event.type == RequestEvent.Type.RESOURCE_METHOD_FINISHED) {
        closeScope()
      } else if (event.type == RequestEvent.Type.FINISHED) {
        MDC.clear()
        span?.end()
        closeScope() // when the resource method never ran (e.g. an exception in a request filter)
      }
    }

    private fun closeScope() {
      scope?.close()
      scope = null
      context = null
    }

    /**
     * Replaces the request's context with one that has this baggage as well. Only while that context is the current
     * one, so the scope swapped is always the innermost and nothing is closed out of order.
     */
    override fun add(key: String, value: String) {
      val current = context
      val currentScope = scope
      // an identity check: the SDK's ThreadLocalContextStorage hands back the instance that was made current. The
      // OpenTelemetry Java agent's bridged storage can return a new wrapper instead, and then every add is dropped
      // here (logged at debug), so compare by contents if the agent is ever used
      if (current == null || currentScope == null || Context.current() !== current) {
        log.debug("baggage {} not added: the request's context is not current", key)
        return
      }

      val name = key.lowercase()
      val withBaggage = Baggage.fromContext(current).toBuilder().put(name, value).build().storeInContext(current)
      currentScope.close()
      scope = withBaggage.makeCurrent()
      context = withBaggage
      MDC.put(name, value)
    }

    private fun processRequest(request: ContainerRequest) {
      // from the root context, never from whatever is current on this thread: only the request's own headers count
      val extractedContext = openTelemetry.propagators.textMapPropagator.extract(
        Context.root(),
        request, extractor
      )

      scope = extractedContext.makeCurrent()
      context = extractedContext
      val extendedUriInfo = request.uriInfo
      val name: Optional<String> = extendedUriInfo.matchedTemplates.stream()
        .map { uriTemplate -> normalizePath(uriTemplate.template) }
        .reduce { a, b -> b + a }
      val path = if (name.isPresent) name.get() else "/"
      span = tracer.spanBuilder("${request.method} ${path}")
        .setSpanKind(SpanKind.SERVER)
        .startSpan()

      val baggage = Baggage.fromContext(Context.current())

      if (baggage.size() > 0) {
        baggage.forEach { k, v -> MDC.put(k, v.value) }
      }

      RequestBaggage.attach(request, this).forEach { (k, v) -> add(k, v) }

      span!!.setAttribute("HTTP_METHOD", request.method)
      span!!.setAttribute("HTTP_SCHEME", request.requestUri.scheme)
      span!!.setAttribute("HTTP_HOST", request.requestUri.host)
      span!!.setAttribute("HTTP_RESOURCE", path)
      span!!.setStatus(StatusCode.OK)
    }
  }

  companion object {
    fun normalizePath(normPath: String?): String {
      var path = normPath
      // ensure that non-empty path starts with /
      if (path == null || "/" == path) {
        path = ""
      } else if (!path.startsWith("/")) {
        path = "/$path"
      }
      // remove trailing /
      if (path.endsWith("/")) {
        path = path.substring(0, path.length - 1)
      }
      return path
    }
  }
}


/**
 * Because the OpenTelemetry baggage is only available in a static context, there is no way we can mock
 * this out, we would have to create an entire in memory instance of the OpenTelemetry stack and then
 * inject a fake header into it. So we create an interface wrapper around it and this should be used in
 * all cases of checking for baggage.
 */
interface BaggageChecker {
  fun baggage(key: String): String?
  fun hasBaggage(key: String): Boolean
  fun asMap(): Map<String, BaggageEntry>

  /**
   * Returns the current context with this baggage added. Contexts can't be changed, so it takes effect only once
   * the caller makes it current (and closes the scope that gives back). While handling an incoming request, use
   * RequestBaggage instead.
   */
  fun addBaggageToCurrentContext(key: String, value: String): Context

  /**
   * Adds the comma separated key=value pairs in the line to the current baggage, puts the result in the MDC, and
   * returns the current context with that baggage (see addBaggageToCurrentContext). Values are URL decoded, as
   * JaxRsContainerRequestMap encodes them, and may contain '='.
   *
   * Nothing takes the entries out of the MDC again: Jersey's request threads clear it for each request, but a caller
   * on any other thread (an executor, a message listener) must clear it when it is done, or later log lines on that
   * thread will carry them.
   */
  fun splitAndAddMDC(line: String): Context
}

class OpenTelemetryBaggageChecker : BaggageChecker {
  override fun baggage(key: String): String? {
    return Baggage.current().getEntryValue(key)
  }

  override fun asMap(): Map<String, BaggageEntry> {
    return Baggage.current().asMap()
  }

  override fun hasBaggage(key: String): Boolean {
    return baggage(key) != null
  }

  // storeInContext returns a new context, it never changes the one passed to it
  override fun addBaggageToCurrentContext(key: String, value: String): Context {
    return Baggage.current().toBuilder().put(key.lowercase(), value).build().storeInContext(Context.current())
  }

  override fun splitAndAddMDC(line: String): Context {
    val builder = Baggage.current().toBuilder()

    line.split(",").forEach { b ->
      val parts = b.split("=", limit = 2)
      if (parts.size == 2 && parts[0].isNotBlank()) {
        builder.put(parts[0].trim(), urlDecoded(parts[1].trim()))
      }
    }

    val baggage = builder.build()

    baggage.forEach { k, v -> MDC.put(k, v.value) }

    return baggage.storeInContext(Context.current())
  }
}

// the inverse of the URLEncoder.encode that JaxRsContainerRequestMap uses; a value that wasn't encoded is kept as is
private fun urlDecoded(value: String): String {
  return try {
    java.net.URLDecoder.decode(value, StandardCharsets.UTF_8)
  } catch (e: IllegalArgumentException) {
    value
  }
}

class BaggageFeature: Feature {
  override fun configure(context: FeatureContext): Boolean {
    context.register(object: AbstractBinder() {
      override fun configure() {
        bind(OpenTelemetryBaggageChecker::class.java).to(BaggageChecker::class.java).`in`(Singleton::class.java)
      }
    })

    return true
  }
}

class ClientTelemetryFeature : Feature {
  override fun configure(context: FeatureContext): Boolean {
    context.register(TelemetryInvocationInterceptor::class.java)
    context.register(BaggageFeature::class.java)

    return true
  }
}

/**
 * When we need to use the OpenTelemetry from another DI context. How the client is bound in is quite complicated
 * as when we can only have one OpenTelemetry instance and it originates in a different context. The Client is also
 * its own context, so we have to pull the opentelemetry + tracer from its original context and bind it to this server
 * based one, and the new client one (which is in turn bound to this server based one).
 *
 * This feature only works with an injector that has completed its service cycle from a different DI context.
 */
class UseTelemetryFeature(private val injector: ServiceLocator) : Feature {
  override fun configure(context: FeatureContext): Boolean {
    context.register(TelemetryApplicationEventListener::class.java)
    context.register(BaggageFeature::class.java)

    val telemetryBinder = object : AbstractBinder() {
      override fun configure() {
        bind(injector.getService(OpenTelemetry::class.java)).to(OpenTelemetry::class.java).`in`(Singleton::class.java)
        bind(injector.getService(Tracer::class.java)).to(Tracer::class.java).`in`(Singleton::class.java)
      }
    }

    context.register(telemetryBinder)

    val client = ClientBuilder.newClient()
      .register(ClientTelemetryFeature::class.java)
      .register(CommonConfiguration::class.java)
      .register(LoggingConfiguration::class.java)
      .register(telemetryBinder)

    context.register(object: AbstractBinder() {
      override fun configure() {
        bind(client).to(Client::class.java).`in`(
          Singleton::class.java
        )
      }
    })

    return true
  }
}

class TelemetryFeature : Feature {
  private val log: Logger = LoggerFactory.getLogger(TelemetryFeature::class.java)

  @ConfigKey("telemetry.logging-enabled")
  var logTelemetry: Boolean? = false

  init {
    DeclaredConfigResolver.resolve(this)
  }

  override fun configure(context: FeatureContext): Boolean {
    context.register(TelemetryApplicationEventListener::class.java)
    context.register(BaggageFeature::class.java)

    // ensure we have no exporters set by default, its just noise
    listOf("otel.traces.exporter", "otel.metrics.exporter", "otel.logs.exporter").forEach { check ->
      if (System.getProperty(check) == null && System.getenv(check.uppercase().replace(".", "_")) == null) {
        System.setProperty(check, "none")
      }
    }

    System.setProperty("otel.service.name", Info.applicationName())
    System.setProperty("otel.java.global-autoconfigure.enabled", "true")

    // this will register tracecontext + baggage by default
    val openTelemetry: OpenTelemetry = AutoConfiguredOpenTelemetrySdk.builder().build().openTelemetrySdk

    val tracer = openTelemetry.getTracer("featurehub")

    log.info("OpenTelemetry configured")

    val client = ClientBuilder.newClient()
      .register(ClientTelemetryFeature::class.java)
      .register(CommonConfiguration::class.java)
      .register(LoggingConfiguration::class.java)

    val telemetryBinder = object : AbstractBinder() {
      override fun configure() {
        bind(openTelemetry).to(OpenTelemetry::class.java).`in`(Singleton::class.java)
        bind(tracer).to(Tracer::class.java).`in`(Singleton::class.java)
      }
    }

    context.register(telemetryBinder)
    client.register(telemetryBinder)

    context.register(object: AbstractBinder() {
      override fun configure() {
        bind(client).to(Client::class.java).`in`(
          Singleton::class.java
        )
      }
    })

    return true
  }
}
