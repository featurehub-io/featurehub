package io.featurehub.web.security.oauth

import groovy.json.JsonOutput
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
    response.getHeaderString("Content-Type") >> "application/x-www-form-urlencoded"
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
      401    | '{"error":"invalid_client","error_description":"Invalid secret"}'      | SsoFailureReason.CONFIGURATION     | "invalid_client"               | "oauth2.providers.keycloak.id and oauth2.providers.keycloak.secret"
      400    | '{"error":"unauthorized_client"}'                                     | SsoFailureReason.CONFIGURATION     | "unauthorized_client"          | "client `ormkorn-client` sign people in with the authorization code flow"
      400    | '{"error":"invalid_grant","error_description":"Code not valid"}'      | SsoFailureReason.CODE_REFUSED      | "invalid_grant"                | "https://kwong-pastry.example.com/oauth/auth"
      200    | '{"error":"bad_verification_code"}'                                   | SsoFailureReason.CODE_REFUSED      | "bad_verification_code"        | "used twice"
      200    | '{"error":"incorrect_client_credentials"}'                            | SsoFailureReason.CONFIGURATION     | "incorrect_client_credentials" | "oauth2.providers.keycloak.secret"
      200    | '{"error":"redirect_uri_mismatch"}'                                   | SsoFailureReason.CONFIGURATION     | "redirect_uri_mismatch"        | "oauth2.redirectUrl (`https://kwong-pastry.example.com/oauth/auth`)"
      400    | '{"error":"unsupported_grant_type"}'                                  | SsoFailureReason.CONFIGURATION     | "unsupported_grant_type"       | "authorization code flow"
      401    | ''                                                                    | SsoFailureReason.CONFIGURATION     | null                           | "ormkorn-client"
      404    | '<html>Not found</html>'                                              | SsoFailureReason.CONFIGURATION     | null                           | "no token endpoint at that URL"
      503    | '<html>Down</html>'                                                   | SsoFailureReason.UNREACHABLE       | null                           | "try again later"
      400    | '{"error":"server_error"}'                                            | SsoFailureReason.UNREACHABLE       | "server_error"                 | "try again later"
  }

  def "an answer without tokens is a configuration problem, not a sign-in"() {
    given:
      request.post(_) >> answer(200, body)
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.reason == SsoFailureReason.CONFIGURATION
      capture.text().contains("not with tokens")
      capture.text().contains(described)
    where:
      body                              | described
      '<html>sign in</html>'            | "20 characters of application/x-www-form-urlencoded that isn't a JSON object"
      '{"token_type":"Bearer"}'         | "a JSON object with the fields [token_type]"
      ''                                | "an empty body"
      'access_token=a&scope=x'          | "that isn't a JSON object"
  }

  def "an answer's body is never logged, as it can hold the tokens"() {
    given:
      request.post(_) >> answer(status, body)
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      thrown(OAuth2LoginException)
      !capture.text().empty
      !capture.text().contains("char-siu-token")
    where:
      status | body
      200    | "access_token=char-siu-token&token_type=bearer"
      200    | '{"accessToken":"char-siu-token"}'
      200    | '"char-siu-token"'
      400    | "access_token=char-siu-token&token_type=bearer"
      500    | '{"access_token":"char-siu-token"}'
  }

  def "an answer that breaks off while it is read is the provider being unreachable, not a wrong setting"() {
    given:
      def response = Mock(Response)
      response.status >> 200
      response.readEntity(String) >> { throw new ProcessingException(new SocketTimeoutException("Read timed out")) }
      request.post(_) >> response
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.reason == SsoFailureReason.UNREACHABLE
      e.cause instanceof ProcessingException
      capture.text().contains("SocketTimeoutException: Read timed out")
      !capture.text().contains("not with tokens")
  }

  def "a refusal whose body can't be read is still a refusal"() {
    given:
      def response = Mock(Response)
      response.status >> 401
      response.readEntity(String) >> { throw new ProcessingException(new SocketTimeoutException("Read timed out")) }
      request.post(_) >> response
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.reason == SsoFailureReason.CONFIGURATION
      capture.text().contains("oauth2.providers.keycloak.secret")
  }

  def "a credential the provider repeats in its error isn't logged or passed on, and the rest of its text is"() {
    given: "a provider that names what it was sent, or sends a token with its error"
      def secret = "keep silent/secret+tofu"
      def confidential = Mock(OAuth2Provider)
      confidential.clientId >> "ormkorn-client"
      confidential.clientSecret >> secret
      confidential.secretInHeader >> true
      confidential.providerName() >> "oauth2-generic"
      confidential.requestTokenUrl() >> "https://idp.example.com/token"
      request.post(_) >> answer(400, JsonOutput.toJson(body))
    when:
      tokenClient.requestAccess("always-wonder-code", confidential)
    then:
      def e = thrown(OAuth2LoginException)
      e.detail == detail
      capture.text().contains(logged)
      ["keep silent", "keep+silent", "keep%20silent", "always-wonder", "char-siu-token", "always",
       "ormkorn-client:keep silent/secret+tofu".bytes.encodeBase64().toString()].every { !capture.text().contains(it) }
    where:
      body                                                                                          | detail           | logged
      [error: "invalid_client", error_description: "Invalid secret: keep silent/secret+tofu (fiona)"]   | "invalid_client" | "error `invalid_client`: Invalid secret: [redacted] (fiona)"
      [error: "invalid_client", error_description: "Sent client_secret=keep+silent%2Fsecret%2Btofu&x"]  | "invalid_client" | "Sent client_secret=[redacted]&x"
      [error: "invalid_client", error_description: "Sent keep%20silent%2Fsecret%2Btofu"]                | "invalid_client" | "Sent [redacted]"
      [error: "invalid_client", error_description: "Sent Basic " +
        "ormkorn-client:keep silent/secret+tofu".bytes.encodeBase64()]                              | "invalid_client" | "Sent Basic [redacted]"
      [error: "invalid_grant", error_description: "Code always-wonder-code not valid"]              | "invalid_grant"  | "Code [redacted] not valid"
      [error: "always-wonder-code"]                                                                 | null             | "error `[redacted]`"
      [error: "invalid_scope", access_token: "char-siu-token", error_description: "char-siu-token lacks email"] | "invalid_scope" | "[redacted] lacks email"
      [error: "invalid_grant", error_description: ("x" * 290) + "always-wonder-code"]               | "invalid_grant"  | "xxx[redacted]"
  }

  def "a token in a refusal isn't logged encoded either, nor is any of two credentials that overlap"() {
    given:
      request.post(_) >> answer(400, JsonOutput.toJson([error: "invalid_scope", (field): token, error_description: said]))
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.detail == "invalid_scope"
      capture.text().contains("error `invalid_scope`: $logged). ")
    where:
      field           | token               | said                                             | logged
      "access_token"  | "char+siu/token"    | "char%2Bsiu%2Ftoken lacks email"                 | "[redacted] lacks email"
      "id_token"      | "char+siu/token"    | "char%2bsiu%2ftoken lacks email"                 | "[redacted] lacks email"
      "refresh_token" | "char siu token"    | "char+siu+token or char%20siu%20token"           | "[redacted] or [redacted]"
      "access_token"  | "secret-char-siu-token" | "got keep-silent-secret-char-siu-token, thanks" | "got [redacted], thanks"
      "access_token"  | "char-siu-token-keep" | "got char-siu-token-keep-silent-secret"        | "got [redacted]"
  }

  def "a token field with no token in it takes nothing out of the provider's text"() {
    given:
      request.post(_) >> answer(400, """{"error":"null_token","access_token":$token,"error_description":"Invalid null value"}""")
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.detail == "null_token"
      capture.text().contains("error `null_token`: Invalid null value). ")
    where:
      token << ["null", '""']
  }

  def "a credential in the token or callback URL isn't logged"() {
    given:
      System.setProperty("oauth2.redirectUrl", "https://kwong-pastry.example.com/oauth/auth?key=tofu-key")
      tokenClient = new OAuth2JerseyClient(client)
      def secretive = Mock(OAuth2Provider)
      secretive.clientId >> "ormkorn-client"
      secretive.clientSecret >> "keep-silent-secret"
      secretive.providerName() >> "oauth2-generic"
      secretive.requestTokenUrl() >> "https://ling:tofu-key@idp.example.com/token?api_key=tofu-key"
      request.post(_) >> { outcome.call() }
    when:
      tokenClient.requestAccess("always-wonder-code", secretive)
    then:
      thrown(OAuth2LoginException)
      capture.text().contains("https://idp.example.com/token")
      !capture.text().contains("tofu-key")
    where:
      outcome << [
        { throw new ProcessingException(new IOException("no answer from https://ling:tofu-key@idp.example.com/token?api_key=tofu-key")) },
        { [getStatus: { 200 }, readEntity: { Class c -> "" }] as StubResponse },
        { [getStatus: { 400 }, readEntity: { Class c -> '{"error":"invalid_grant"}' }] as StubResponse },
      ]
  }

  /** a response to answer with from a where block, which can't use mocks */
  static abstract class StubResponse extends Response {}

  def "a token endpoint that can't be reached says so, with why"() {
    given:
      request.post(_) >> { throw new ProcessingException(new UnknownHostException("idp.example.com")) }
    when:
      tokenClient.requestAccess("always-wonder-code", provider)
    then:
      def e = thrown(OAuth2LoginException)
      e.reason == SsoFailureReason.UNREACHABLE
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
