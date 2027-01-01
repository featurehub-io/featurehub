package io.featurehub.lifecycle

import io.opentelemetry.api.baggage.Baggage
import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator
import io.opentelemetry.context.Context
import io.opentelemetry.context.propagation.ContextPropagators
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.sdk.common.CompletableResultCode
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import jakarta.ws.rs.client.ClientRequestContext
import jakarta.ws.rs.client.ClientResponseContext
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.core.MultivaluedHashMap
import org.slf4j.MDC
import spock.lang.Specification

class TelemetryClientAndBaggageSpec extends Specification {
  static class CollectingExporter implements SpanExporter {
    List<SpanData> spans = []

    CompletableResultCode export(Collection<SpanData> s) { spans.addAll(s); return CompletableResultCode.ofSuccess() }

    CompletableResultCode flush() { CompletableResultCode.ofSuccess() }

    CompletableResultCode shutdown() { CompletableResultCode.ofSuccess() }
  }

  def cleanup() {
    MDC.clear()
  }

  ClientRequestContext clientRequest(String method, String uri) {
    def props = [:]
    ClientRequestContext request = Stub() {
      getMethod() >> method
      getUri() >> URI.create(uri)
      getHeaders() >> new MultivaluedHashMap<String, Object>()
      setProperty(_, _) >> { String k, Object v -> props[k] = v }
      getProperty(_) >> { String k -> props[k] }
    }
    return request
  }

  def "an outgoing call's span never carries the path or query, where keys and secrets live"() {
    given:
      def exporter = new CollectingExporter()
      def tracer = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(exporter)).build().get('test')
      def otel = OpenTelemetry.propagating(ContextPropagators.create(W3CBaggagePropagator.getInstance()))
      def interceptor = new TelemetryInvocationInterceptor(otel, tracer)
      def secret = 'ormkornaphat-secret-key'
      def request = clientRequest('GET', "http://dacha2:8600/v2/environment/${UUID.randomUUID()}/${secret}/permissions/kwong_pastry?sirilak=1")
    when:
      interceptor.beforeRequest(request)
      interceptor.afterRequest(request, Stub(ClientResponseContext))
    then:
      exporter.spans.size() == 1
      def span = exporter.spans[0]
      span.name == 'GET dacha2'
      span.attributes.asMap().values().every { !it.toString().contains(secret) && !it.toString().contains('/') }
      span.attributes.asMap().find { it.key.key == 'HTTP_HOST' }.value == 'dacha2'
  }

  def "a span is named after the host even when it isn't a valid RFC 2396 host: #uri"() {
    expect:
      TelemetryInvocationInterceptor.clientSpanName('GET', URI.create(uri)) == name
    where:
      uri                                             || name
      'http://dacha2:8600/v2/x'                       || 'GET dacha2'
      'http://featurehub_dacha2:8600/v2/x'            || 'GET featurehub_dacha2'
      'http://ling:secret@featurehub_dacha2:8600/v2/x' || 'GET featurehub_dacha2'
      'http://featurehub_dacha2/v2/x'                 || 'GET featurehub_dacha2'
      'http://[::1]:8600/v2/x'                        || 'GET [::1]'
      '/relative/path'                                || 'GET'
  }

  def "addBaggageToCurrentContext returns a context holding the baggage"() {
    given:
      def checker = new OpenTelemetryBaggageChecker()
    when:
      def ctx = checker.addBaggageToCurrentContext('X-FH-UID', 'lingling')
    then:
      Baggage.fromContext(ctx).getEntryValue('x-fh-uid') == 'lingling'
      Baggage.current().getEntryValue('x-fh-uid') == null // contexts never change, it is only current once made so
  }

  def "splitAndAddMDC puts the line's baggage in the MDC and returns a context holding it"() {
    given:
      def checker = new OpenTelemetryBaggageChecker()
    when:
      def ctx = checker.splitAndAddMDC('x-fh-uid=lingling, x-fh-reqid=chago,nonsense')
    then:
      MDC.get('x-fh-uid') == 'lingling'
      MDC.get('x-fh-reqid') == 'chago'
      Baggage.fromContext(ctx).getEntryValue('x-fh-uid') == 'lingling'
      Baggage.fromContext(ctx).getEntryValue('x-fh-reqid') == 'chago'
  }

  def "splitAndAddMDC decodes values, which may contain '='"() {
    given:
      def checker = new OpenTelemetryBaggageChecker()
    when:
      def ctx = checker.splitAndAddMDC('x-fh-uid=' + URLEncoder.encode('kwong pastry & char-siu', 'UTF-8') + ',x-fh-reqid=a=b,x-fh-raw=100%')
    then:
      MDC.get('x-fh-uid') == 'kwong pastry & char-siu'
      MDC.get('x-fh-reqid') == 'a=b'
      MDC.get('x-fh-raw') == '100%'
      Baggage.fromContext(ctx).getEntryValue('x-fh-reqid') == 'a=b'
  }

  def "splitAndAddMDC keeps the baggage that is already current"() {
    given:
      def checker = new OpenTelemetryBaggageChecker()
      def scope = Baggage.builder().put('x-fh-reqid', 'tofu').build().storeInContext(Context.root()).makeCurrent()
    when:
      def ctx = checker.splitAndAddMDC('x-fh-uid=orm')
    then:
      MDC.get('x-fh-reqid') == 'tofu'
      Baggage.fromContext(ctx).getEntryValue('x-fh-reqid') == 'tofu'
      Baggage.fromContext(ctx).getEntryValue('x-fh-uid') == 'orm'
    cleanup:
      scope?.close()
  }

  def "a caller cannot send baggage for a key that a baggage source owns, and the source still adds its own"() {
    given:
      WebBaggageSource auth = Stub() {
        ownedKeys() >> (['X-FH-UID'] as Set)
        sourceBaggage(_) >> [new kotlin.Pair('x-fh-uid', 'orm')]
      }
      def map = new JaxRsContainerRequestMap(['x-fh-reqid', 'x-fh-uid'], [auth])
      ContainerRequestContext request = Stub() {
        getHeaderString(_) >> 'x-fh-uid=fiona,x-fh-reqid=kwong'
      }
    expect:
      map.get(request, 'baggage') == 'x-fh-uid=orm,x-fh-reqid=kwong'
  }

  def "the baggage header is filtered however the key string was made"() {
    given:
      def map = new JaxRsContainerRequestMap(['x-fh-uid'], [])
      ContainerRequestContext request = Stub() {
        getHeaderString(_) >> 'x-fh-uid=ling,secret=char-siu'
      }
    expect: "a key that is equal to 'baggage', but not the same string object, still only lets allowed entries through"
      map.get(request, new String('BAGGAGE'.toCharArray())) == 'x-fh-uid=ling'
      map.get(request, new String('baggage'.toCharArray())) == 'x-fh-uid=ling'
  }
}
