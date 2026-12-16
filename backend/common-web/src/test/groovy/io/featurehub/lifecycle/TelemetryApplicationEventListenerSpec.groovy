package io.featurehub.lifecycle

import cd.connect.app.config.ThreadLocalConfigurationSource
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.api.baggage.Baggage
import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator
import io.opentelemetry.context.propagation.ContextPropagators
import org.glassfish.hk2.api.IterableProvider
import org.glassfish.jersey.internal.MapPropertiesDelegate
import org.glassfish.jersey.server.ContainerRequest
import org.glassfish.jersey.server.monitoring.RequestEvent
import org.slf4j.MDC
import spock.lang.Specification

import java.util.concurrent.Executors

class TelemetryApplicationEventListenerSpec extends Specification {
  TelemetryApplicationEventListener listener

  def setup() {
    ThreadLocalConfigurationSource.createContext(["opentelemetry.valid-baggage-headers": "cucumberScenarioId"])
    def openTelemetry = OpenTelemetry.propagating(ContextPropagators.create(W3CBaggagePropagator.getInstance()))
    IterableProvider<WebBaggageSource> noSources = Stub() {
      iterator() >> [].iterator()
    }
    listener = new TelemetryApplicationEventListener(openTelemetry, OpenTelemetry.noop().getTracer("test"), noSources)
  }

  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
    MDC.clear()
  }

  ContainerRequest request(String baggage) {
    def request = new ContainerRequest(URI.create("http://slice-edge:8064/"), URI.create("http://slice-edge:8064/features"),
      "GET", null, new MapPropertiesDelegate(), null)
    if (baggage) {
      request.header("baggage", baggage)
    }
    return request
  }

  RequestEvent event(RequestEvent.Type type, ContainerRequest request) {
    RequestEvent event = Stub() {
      getType() >> type
      getContainerRequest() >> request
    }
    return event
  }

  // Edge's /features is async: the request thread matches it and runs the resource method, and another thread
  // resumes the response, so FINISHED happens there.
  def "an async request leaves nothing behind for the next request on its thread"() {
    given: "a request with baggage that finishes on another thread"
      def withBaggage = request("cucumberScenarioId=kwongling01")
      def first = listener.onRequest(event(RequestEvent.Type.START, withBaggage))
      first.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, withBaggage))
      def inRequest = [baggage: Baggage.current().getEntryValue("cucumberScenarioId"), mdc: MDC.get("cucumberScenarioId")]
      first.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, withBaggage))
      def pool = Executors.newSingleThreadExecutor()
      pool.submit({ first.onEvent(event(RequestEvent.Type.FINISHED, withBaggage)) } as Runnable).get()
      pool.shutdown()
    when: "the next request on this thread has no baggage"
      def withoutBaggage = request(null)
      def second = listener.onRequest(event(RequestEvent.Type.START, withoutBaggage))
      def mdcAtStart = MDC.get("cucumberScenarioId")
      second.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, withoutBaggage))
      def baggageInSecond = Baggage.current().getEntryValue("cucumberScenarioId")
      def mdcInSecond = MDC.get("cucumberScenarioId")
      second.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, withoutBaggage))
      second.onEvent(event(RequestEvent.Type.FINISHED, withoutBaggage))
    then:
      inRequest == [baggage: "kwongling01", mdc: "kwongling01"]
      mdcAtStart == null
      baggageInSecond == null
      mdcInSecond == null
      Baggage.current().isEmpty()
  }

  def "a request's baggage is current while its resource method runs and is gone once the request finishes"() {
    given:
      def withBaggage = request("cucumberScenarioId=ormkornaphat")
      def listen = listener.onRequest(event(RequestEvent.Type.START, withBaggage))
    when:
      listen.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, withBaggage))
      def during = Baggage.current().getEntryValue("cucumberScenarioId")
      listen.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, withBaggage))
      def mdcWhileResponding = MDC.get("cucumberScenarioId")
      listen.onEvent(event(RequestEvent.Type.FINISHED, withBaggage))
    then:
      during == "ormkornaphat"
      mdcWhileResponding == "ormkornaphat"
      MDC.get("cucumberScenarioId") == null
      Baggage.current().isEmpty()
  }

  def "baggage added while handling a request is current for the rest of it, and gone once it finishes"() {
    given:
      def req = request("cucumberScenarioId=lingling")
      def listen = listener.onRequest(event(RequestEvent.Type.START, req))
      listen.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, req))
    when: "the caller is worked out"
      RequestBaggage.add(req, "x-fh-uid", "kwong-pastry")
      def during = [uid: Baggage.current().getEntryValue("x-fh-uid"), mdc: MDC.get("x-fh-uid"),
                    header: Baggage.current().getEntryValue("cucumberScenarioId")]
      listen.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, req))
      listen.onEvent(event(RequestEvent.Type.FINISHED, req))
    then:
      during == [uid: "kwong-pastry", mdc: "kwong-pastry", header: "lingling"]
      Baggage.current().isEmpty()
      MDC.get("x-fh-uid") == null
  }

  def "baggage added before the telemetry listener has seen the request is added when it does"() {
    given:
      def req = request(null)
      def listen = listener.onRequest(event(RequestEvent.Type.START, req))
    when:
      RequestBaggage.add(req, "x-fh-uid", "orm")
      listen.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, req))
      def during = Baggage.current().getEntryValue("x-fh-uid")
      listen.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, req))
      listen.onEvent(event(RequestEvent.Type.FINISHED, req))
    then:
      during == "orm"
      Baggage.current().isEmpty()
  }

  def "the next request on the thread doesn't get the last one's added baggage"() {
    given:
      def first = request(null)
      def listenFirst = listener.onRequest(event(RequestEvent.Type.START, first))
      listenFirst.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, first))
      RequestBaggage.add(first, "x-fh-uid", "sirilak")
      listenFirst.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, first))
      listenFirst.onEvent(event(RequestEvent.Type.FINISHED, first))
    when:
      def second = request(null)
      def listenSecond = listener.onRequest(event(RequestEvent.Type.START, second))
      listenSecond.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, second))
      def inSecond = Baggage.current().getEntryValue("x-fh-uid")
      listenSecond.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, second))
      listenSecond.onEvent(event(RequestEvent.Type.FINISHED, second))
    then:
      inSecond == null
      Baggage.current().isEmpty()
  }

  def "baggage added once the request's context has gone is dropped rather than left on the thread"() {
    given:
      def req = request(null)
      def listen = listener.onRequest(event(RequestEvent.Type.START, req))
      listen.onEvent(event(RequestEvent.Type.REQUEST_MATCHED, req))
      listen.onEvent(event(RequestEvent.Type.RESOURCE_METHOD_FINISHED, req))
    when:
      RequestBaggage.add(req, "x-fh-uid", "chago")
      listen.onEvent(event(RequestEvent.Type.FINISHED, req))
    then:
      Baggage.current().isEmpty()
  }
}
