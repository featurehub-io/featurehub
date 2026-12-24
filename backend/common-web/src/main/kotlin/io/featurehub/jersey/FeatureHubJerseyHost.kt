package io.featurehub.jersey

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.health.CommonFeatureHubFeatures
import io.featurehub.lifecycle.ApplicationLifecycleManager
import io.featurehub.lifecycle.DrainExecutorPool
import io.featurehub.lifecycle.LifecycleListeners
import io.featurehub.lifecycle.LifecycleStatus
import io.featurehub.lifecycle.LifecycleTransition
import io.featurehub.utils.FallbackPropertyConfig
import io.prometheus.client.Gauge
import org.glassfish.grizzly.http.server.ErrorPageGenerator
import org.glassfish.grizzly.http.server.HttpHandlerChain
import org.glassfish.grizzly.http.server.HttpHandlerRegistration
import org.glassfish.grizzly.http.server.HttpServer
import org.glassfish.grizzly.http.server.NetworkListener
import org.glassfish.grizzly.http.server.Request
import org.glassfish.grizzly.http2.Http2AddOn
import org.glassfish.grizzly.threadpool.ThreadPoolConfig
import org.glassfish.grizzly.threadpool.VirtualThreadExecutorService
import org.glassfish.grizzly.utils.Charsets
import org.glassfish.jersey.grizzly2.httpserver.HttpGrizzlyContainer
import org.glassfish.jersey.server.ResourceConfig
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.net.URI
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean


class FeatureHubJerseyHost(private val config: ResourceConfig) {
  companion object {
    // one per process: an application runs a host on its main port and another on its monitoring port
    private val workerThreadsGauge: Gauge = Gauge.build(
      "grizzly_worker_threads",
      "Virtual threads Grizzly is running requests on, by listener port. Requests that have been suspended " +
        "(SSE, async GET) are not counted once their resource method returns."
    ).labelNames("port").register()
  }

  private val log: Logger = LoggerFactory.getLogger(FeatureHubJerseyHost::class.java)

  @ConfigKey("server.port")
  var port: Int? = 8903

  @ConfigKey("server.gracePeriodInSeconds")
  var gracePeriod: Int? = 10

  var allowedWebHosting = true

  // what start() made, so stop() can undo it
  private var server: HttpServer? = null
  private var workerPool: ExecutorService? = null
  private var portLabel: String? = null
  private val stopped = AtomicBoolean(false)
  private var jerseyPrefixes = listOf("/mr-api/*", "/saml/*", "/oauth/*", "/scim/*", "/features", "/features/*", "/info/*",
    "/dacha2/*", "/mcp", "/mcp/*", "/.well-known/*")

  init {
    DeclaredConfigResolver.resolve(this)

    var prefixes = FallbackPropertyConfig.getConfig("jersey.prefixes")

    if (prefixes != null) {
      jerseyPrefixes = prefixes.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toList()
    }

    config.register(CommonFeatureHubFeatures::class.java)
    LifecycleListeners.shutdown(DrainExecutorPool::class.java, config)
  }

  /**
   * Route extra url patterns (e.g. the maintenance endpoints) to Jersey on this host, in addition to the configured
   * jersey prefixes. Used by the internal monitoring port for endpoints that must never be on the main port.
   */
  fun additionalJerseyPrefixes(vararg prefixes: String): FeatureHubJerseyHost {
    jerseyPrefixes = (jerseyPrefixes + prefixes).distinct()
    return this
  }

  fun disallowWebHosting(): FeatureHubJerseyHost {
    allowedWebHosting = false
    return this
  }

  fun start(): FeatureHubJerseyHost {
    return start(port!!)
  }

  fun start(overridePort: Int): FeatureHubJerseyHost {
    val offsetPath = FallbackPropertyConfig.getConfig("featurehub.url-path", "/")
    val BASE_URI = URI.create(String.format("http://0.0.0.0:%d%s", overridePort, offsetPath))
//    val server = GrizzlyHttpServerFactory.createHttpServer(BASE_URI, config, false)

    val listener = NetworkListener("grizzly", NetworkListener.DEFAULT_NETWORK_HOST, overridePort)

    // each request runs on its own virtual thread rather than on a fixed pool of platform threads, so requests that
    // block (database, redis, outbound http) no longer tie up a scarce worker. The transport does not own a pool
    // it is given, so we shut it down ourselves once the server has stopped. Grizzly's pool gives its threads an
    // uncaught exception handler that logs at WARNING, as Jersey's JerseyProcessingUncaughtExceptionHandler did.
    val workerPool = VirtualThreadExecutorService.createInstance(
      ThreadPoolConfig.defaultConfig()
        .setPoolName("grizzly-http-server")
        .setMaxPoolSize(-1)
        .setInitialClassLoader(FeatureHubJerseyHost::class.java.classLoader)
    )
    listener.transport.workerThreadPool = workerPool
    this.workerPool = workerPool

    val portLabel = overridePort.toString()
    this.portLabel = portLabel
    workerThreadsGauge.setChild<Gauge>(object : Gauge.Child() {
      override fun get(): Double = workerPool.size.toDouble()
    }, portLabel)

    listener.registerAddOn(Http2AddOn())

    val server = HttpServer()
    // if some error occurs even before our error handlers, fundamentally in
    server.serverConfiguration.defaultErrorPageGenerator = object: ErrorPageGenerator {
      override fun generate(
        request: Request?,
        status: Int,
        reasonPhrase: String?,
        description: String?,
        exception: Throwable?
      ): String {
        log.error("error occurred in grizzly", exception)
        return ""
      }
    }
    server.addListener(listener)

    val serverConfig = server.serverConfiguration

    val handlerChain = HttpHandlerChain(server)

    val resourceHandler =  HttpGrizzlyContainer.makeHandler(config)

    val contextPath: String =
      if (offsetPath.endsWith("/")) offsetPath.substring(0, offsetPath.length - 1) else offsetPath

    val amHosting = (allowedWebHosting && FallbackPropertyConfig.getConfig("run.nginx") != null)
    if (amHosting) {
      log.info("starting with web asset support - adding default path")

      handlerChain.addHandler(DelegatingHandler(AdminAppStaticHttpHandler(offsetPath)),
          arrayOf(HttpHandlerRegistration.Builder().contextPath(contextPath).urlPattern("").build()))
    }

    val resourceHandlerPatterns = mutableListOf<HttpHandlerRegistration>()
    // we have been mounted to respond at /foo/featurehub, so we need to mount and response at / as well (secondarily)
    if (contextPath != "/") {
      resourceHandlerPatterns.add(HttpHandlerRegistration.Builder().contextPath("").urlPattern("/metrics").build())
      resourceHandlerPatterns.add(HttpHandlerRegistration.Builder().contextPath("").urlPattern("/health/*").build())

      if (jerseyPrefixes.contains("/dacha2/*")) {
        resourceHandlerPatterns.add(HttpHandlerRegistration.Builder().contextPath("").urlPattern("/dacha2/*").build())
      }
    }

    resourceHandlerPatterns.add(HttpHandlerRegistration.Builder().contextPath(contextPath).urlPattern("/metrics").build())
    resourceHandlerPatterns.add(HttpHandlerRegistration.Builder().contextPath(contextPath).urlPattern("/health/*").build())

    jerseyPrefixes.forEach { prefix ->
      resourceHandlerPatterns.add(HttpHandlerRegistration.Builder().contextPath(contextPath).urlPattern(prefix).build())
    }

    handlerChain.addHandler(resourceHandler, resourceHandlerPatterns.toTypedArray())

    if (amHosting) {
      log.info("starting with web asset support - adding remaining paths")

      handlerChain.addHandler(DelegatingHandler(AdminAppStaticHttpHandler(offsetPath)),
        arrayOf(HttpHandlerRegistration.Builder().contextPath(contextPath).urlPattern("/*").build()))

//      val assetHandlingPatterns  = mutableListOf<HttpHandlerRegistration>()
//
//      listOf("*").forEach {
//        assetHandlingPatterns.add(HttpHandlerRegistration.Builder().contextPath(contextPath).urlPattern(it).build())
//      }
//
//      handlerChain.addHandler(DelegatingHandler(AdminAppStaticHttpHandler(offsetPath)), assetHandlingPatterns.toTypedArray())
    }

    serverConfig.addHttpHandler(handlerChain)
    serverConfig.isPassTraceRequest = true
    serverConfig.defaultQueryEncoding = Charsets.UTF8_CHARSET

    this.server = server

    ApplicationLifecycleManager.registerListener { trans: LifecycleTransition ->
      if (trans.next == LifecycleStatus.TERMINATING) {
        stop()
      }
    }

    server.start()

    log.info("server started on {} with http/2 enabled", BASE_URI.toString())

    return this
  }

  /**
   * Stops the server, waiting up to the grace period for requests in progress, then shuts down its Jersey application
   * (and so the LifecycleShutdown listeners) and its worker pool, and removes its worker thread gauge. Called when the
   * application terminates; calling it again does nothing.
   */
  fun stop() {
    val server = server ?: return
    if (!stopped.compareAndSet(false, true)) {
      return
    }

    try {
      server.shutdown(gracePeriod!!.toLong(), TimeUnit.SECONDS).get()
    } catch (e: InterruptedException) {
      Thread.currentThread().interrupt()
      log.error("Failed to shutdown server in {} seconds", gracePeriod)
    } catch (e: ExecutionException) {
      log.error("Failed to shutdown server in {} seconds", gracePeriod)
    } finally {
      // the graceful shutdown only closes the listeners (Grizzly 5 no longer does the rest of shutdownNow() after it).
      // This destroys the handlers, which is what has Jersey tell the LifecycleShutdown listeners to shut down.
      server.shutdownNow()
      workerPool?.shutdown()
      portLabel?.let { workerThreadsGauge.remove(it) }
    }
  }
}
