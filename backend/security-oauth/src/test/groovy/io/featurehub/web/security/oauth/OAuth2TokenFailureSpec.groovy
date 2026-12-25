package io.featurehub.web.security.oauth

import io.featurehub.web.security.oauth.providers.OAuth2Provider
import jakarta.ws.rs.ProcessingException
import jakarta.ws.rs.client.Client
import jakarta.ws.rs.client.Invocation
import jakarta.ws.rs.client.WebTarget
import jakarta.ws.rs.core.Response
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import spock.lang.Specification

import java.util.concurrent.CopyOnWriteArrayList

/** what the server does, and logs, when the provider's token endpoint won't exchange a sign-in's code */
class OAuth2TokenFailureSpec extends Specification {
  static class Capture extends AbstractAppender {
    final List<LogEvent> events = new CopyOnWriteArrayList<>()

    Capture() {
      super("oauth2-token-capture", null, null, true, Property.EMPTY_ARRAY)
      start()
    }

    @Override
    void append(LogEvent event) {
      events.add(event.toImmutable())
    }

    String text() { events.collect { it.message.formattedMessage }.join("\n") }
  }

  Capture capture
  Client client
  Invocation.Builder request
  OAuth2Provider provider
  OAuth2JerseyClient tokenClient

  def setup() {
    System.setProperty("oauth2.redirectUrl", "https://kwong-pastry.example.com/oauth/auth")
    capture = new Capture()
    def ctx = (LoggerContext) LogManager.getContext(false)
    ctx.configuration.getLoggerConfig("io.featurehub.web.security.oauth").addAppender(capture, Level.ALL, null)
    ctx.updateLoggers()

    client = Mock()
    request = Mock()
    def target = Mock(WebTarget)
    client.target(_ as String) >> target
    target.request() >> request
    request.accept(_) >> request
    request.header(_, _) >> request

    provider = Mock()
    provider.clientId >> "ormkorn-client"
    provider.clientSecret >> "keep-silent-secret"
    provider.providerName() >> "oauth2-keycloak"
    provider.requestTokenUrl() >> "https://idp.example.com/token"

    tokenClient = new OAuth2JerseyClient(client)
  }

  def cleanup() {
    def ctx = (LoggerContext) LogManager.getContext(false)
    ctx.configuration.getLoggerConfig("io.featurehub.web.security.oauth").removeAppender(capture.name)
    ctx.updateLoggers()
    System.clearProperty("oauth2.redirectUrl")
  }

  private Response answer(int status, String body) {
    def response = Mock(Response)
    response.status >> status
    response.readEntity(String) >> body
    return response
  }

  def "tokens from the token endpoint are returned"() {
    given:
      request.post(_) >> answer(200, '{"access_token":"a.b.c","id_token":"d.e.f","token_type":"Bearer"}')
    when:
      def result = tokenClient.requestAccess("always-wonder-code", provider)
    then:
      result.accessToken == "a.b.c"
      result.idToken == "d.e.f"
  }

  def "a refusal says what kind of problem it is, passes on the provider's code and logs what to check"() {
    given:
      request.post(_) >> answer(status, body)
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.reason == reason
      e.detail == detail
    and: "the log names the provider, the token endpoint and what to check"
      def log = capture.text()
      log.contains("oauth2-keycloak")
      log.contains("https://idp.example.com/token")
      log.contains(hint)
    and: "never the code or the secret"
      !log.contains("always-wonder-code")
      !log.contains("keep-silent-secret")
    where:
      status | body                                                                  | reason                                | detail                         | hint
      401    | '{"error":"invalid_client","error_description":"Invalid secret"}'      | OAuth2FailureReason.CONFIGURATION     | "invalid_client"               | "oauth2.providers.keycloak.id and oauth2.providers.keycloak.secret"
      400    | '{"error":"unauthorized_client"}'                                     | OAuth2FailureReason.CONFIGURATION     | "unauthorized_client"          | "client `ormkorn-client` sign people in with the authorization code flow"
      400    | '{"error":"invalid_grant","error_description":"Code not valid"}'      | OAuth2FailureReason.CODE_REFUSED      | "invalid_grant"                | "https://kwong-pastry.example.com/oauth/auth"
      200    | '{"error":"bad_verification_code"}'                                   | OAuth2FailureReason.CODE_REFUSED      | "bad_verification_code"        | "used twice"
      200    | '{"error":"incorrect_client_credentials"}'                            | OAuth2FailureReason.CONFIGURATION     | "incorrect_client_credentials" | "oauth2.providers.keycloak.secret"
      200    | '{"error":"redirect_uri_mismatch"}'                                   | OAuth2FailureReason.CONFIGURATION     | "redirect_uri_mismatch"        | "oauth2.redirectUrl (`https://kwong-pastry.example.com/oauth/auth`)"
      400    | '{"error":"unsupported_grant_type"}'                                  | OAuth2FailureReason.CONFIGURATION     | "unsupported_grant_type"       | "authorization code flow"
      401    | ''                                                                    | OAuth2FailureReason.CONFIGURATION     | null                           | "ormkorn-client"
      404    | '<html>Not found</html>'                                              | OAuth2FailureReason.CONFIGURATION     | null                           | "no token endpoint at that URL"
      503    | '<html>Down</html>'                                                   | OAuth2FailureReason.UNREACHABLE       | null                           | "try again later"
      400    | '{"error":"server_error"}'                                            | OAuth2FailureReason.UNREACHABLE       | "server_error"                 | "try again later"
  }

  def "an answer without tokens is a configuration problem, not a sign-in"() {
    given:
      request.post(_) >> answer(200, body)
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.reason == OAuth2FailureReason.CONFIGURATION
      capture.text().contains("not with tokens")
    where:
      body << ['<html>sign in</html>', '{"token_type":"Bearer"}', '', 'access_token=a&scope=x']
  }

  def "a token endpoint that can't be reached says so, with why"() {
    given:
      request.post(_) >> { throw new ProcessingException(new UnknownHostException("idp.example.com")) }
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.reason == OAuth2FailureReason.UNREACHABLE
      capture.text().contains("UnknownHostException: idp.example.com")
      capture.text().contains("couldn't reach")
  }

  def "an error code that isn't one is not passed on, and the provider's text is kept to one line in the log"() {
    given:
      request.post(_) >> answer(400, '{"error":"<script>chago</script>","error_description":"line one\\nline two"}')
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.detail == null
      capture.text().contains("line one line two")
  }
}
