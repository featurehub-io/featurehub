package io.featurehub.web.security.oauth

import kotlin.jvm.functions.Function1
import spock.lang.Specification

class OAuth2ConfigCheckSpec extends Specification {
  Map<String, String> config

  def setup() {
    config = [
      "oauth2.redirectUrl"            : "https://kwong-pastry.example.com/oauth/auth",
      "oauth2.adminUiUrlSuccess"      : "https://kwong-pastry.example.com/",
      "oauth2.adminUiUrlFailure"      : "https://kwong-pastry.example.com/oauth2-failure",
      "oauth2.providers.google.id"    : "ling-client",
      "oauth2.providers.google.secret": "juad-secret",
    ]
  }

  private Function1<String, String> source() {
    return { String key -> config[key] } as Function1<String, String>
  }

  private List<String> problems(List<String> providers) {
    return OAuth2ConfigCheck.INSTANCE.problems(providers, source())
  }

  def "complete settings have no problems"() {
    expect:
      problems(["oauth2-google"]).empty
  }

  def "a provider FeatureHub doesn't have is named, with the ones it does"() {
    when:
      def found = problems(["oauth2-google", "oauth2-omu"])
    then:
      found.size() == 1
      found[0].contains("`oauth2-omu`")
      found[0].contains("oauth2-generic")
  }

  def "each missing or blank setting a provider needs is named"() {
    given:
      config.remove("oauth2.providers.google.secret")
      config["oauth2.providers.google.id"] = "  "
    when:
      def found = problems(["oauth2-google"])
    then:
      found.size() == 2
      found.any { it.startsWith("oauth2.providers.google.id must be set") }
      found.any { it.startsWith("oauth2.providers.google.secret must be set") }
  }

  def "the callback and Admin UI URLs must be full http or https URLs"() {
    given:
      config[key] = value
    when:
      def found = problems(["oauth2-google"])
    then:
      found.size() == 1
      found[0].startsWith(key)
    where:
      key                        | value
      "oauth2.redirectUrl"       | null
      "oauth2.redirectUrl"       | "/oauth/auth"
      "oauth2.adminUiUrlSuccess" | "ftp://kwong-pastry.example.com/"
      "oauth2.adminUiUrlFailure" | "https://kwong pastry/oauth2-failure"
      "oauth2.adminUiUrlFailure" | "kwong-pastry.example.com/oauth2-failure"
  }

  def "the generic provider needs its URLs, which must be URLs, and the text for its button"() {
    given:
      config.putAll([
        "oauth2.providers.generic.id"                  : "fwend",
        "oauth2.providers.generic.secret"              : "char-siu",
        "oauth2.providers.generic.auth-url"            : "idp.example.com/authorize",
        "oauth2.providers.generic.icon.url"            : "https://kwong-pastry.example.com/icon.png",
        "oauth2.providers.generic.icon.background-color": "0xFFF44336",
      ])
    when:
      def found = problems(["oauth2-generic"])
    then:
      found.size() == 3
      found.any { it.startsWith("oauth2.providers.generic.auth-url is `idp.example.com/authorize`") }
      found.any { it.startsWith("oauth2.providers.generic.token-url must be set") }
      found.any { it.startsWith("oauth2.providers.generic.icon.text must be set") }
  }

  def "azure needs its tenant and keycloak its url and realm"() {
    given:
      config.putAll([
        "oauth2.providers.azure.id"       : "uni",
        "oauth2.providers.azure.secret"   : "tofu",
        "oauth2.providers.keycloak.id"    : "abu-chicken-kwong",
        "oauth2.providers.keycloak.secret": "kohn-kaen",
        "oauth2.providers.keycloak.url"   : "keycloak:8080",
      ])
    when:
      def found = problems(["oauth2-azure", "oauth2-keycloak"])
    then:
      found.size() == 3
      found.any { it.startsWith("oauth2.providers.azure.tenant must be set") }
      found.any { it.startsWith("oauth2.providers.keycloak.url is `keycloak:8080`") }
      found.any { it.startsWith("oauth2.providers.keycloak.realm must be set") }
  }

  def "a host with an underscore, such as a Docker service's name, is a host"() {
    given:
      config["oauth2.redirectUrl"] = "http://feature_hub:8085/oauth/auth"
      config.putAll([
        "oauth2.providers.generic.id"                  : "fwend",
        "oauth2.providers.generic.secret"              : "char-siu",
        "oauth2.providers.generic.auth-url"            : "https://idp.example.com/authorize",
        "oauth2.providers.generic.token-url"           : "http://fh_keycloak:8080/token",
        "oauth2.providers.generic.icon.url"            : "https://kwong-pastry.example.com/icon.png",
        "oauth2.providers.generic.icon.background-color": "0xFFF44336",
        "oauth2.providers.generic.icon.text"           : "Kwong Pastry",
      ])
    expect:
      problems(["oauth2-generic"]).empty
  }

  def "a credential in a URL that is wrong isn't in the message"() {
    given:
      config["oauth2.redirectUrl"] = "https://kwong pastry/oauth/auth?api_key=tofu-key"
    when:
      OAuth2ConfigCheck.INSTANCE.check(["oauth2-google"], source())
    then:
      def e = thrown(IllegalStateException)
      e.message.contains("oauth2.redirectUrl")
      !e.message.contains("tofu-key")
  }

  def "misconfigured settings stop the server, naming every problem"() {
    given:
      config.remove("oauth2.redirectUrl")
      config.remove("oauth2.providers.google.id")
    when:
      OAuth2ConfigCheck.INSTANCE.check(["oauth2-google"], source())
    then:
      def e = thrown(IllegalStateException)
      e.message.contains("oauth2.redirectUrl must be set")
      e.message.contains("oauth2.providers.google.id must be set")
  }

  def "complete settings start, even with a callback a proxy serves at another path"() {
    given:
      config["oauth2.redirectUrl"] = "https://kwong-pastry.example.com/sso/callback"
    when:
      OAuth2ConfigCheck.INSTANCE.check(["oauth2-google"], source())
    then:
      noExceptionThrown()
  }

  private void genericButton() {
    config.putAll([
      "oauth2.providers.generic.id"                  : "fwend",
      "oauth2.providers.generic.secret"              : "char-siu",
      "oauth2.providers.generic.icon.url"            : "https://kwong-pastry.example.com/icon.png",
      "oauth2.providers.generic.icon.background-color": "0xFFF44336",
      "oauth2.providers.generic.icon.text"           : "Sign in with Kwong Pastry",
    ])
  }

  def "the generic provider needs no auth-url or token-url when it has an issuer or metadata url"() {
    given:
      genericButton()
      config[key] = "https://idp.kwong-pastry.example.com/isaan"
    expect:
      problems(["oauth2-generic"]).empty
    where:
      key << ["oauth2.providers.generic.issuer", "oauth2.providers.generic.metadata-url"]
  }

  def "without either, a missing token-url says the issuer could find it"() {
    given:
      genericButton()
      config["oauth2.providers.generic.auth-url"] = "https://idp.kwong-pastry.example.com/authorize"
    when:
      def found = problems(["oauth2-generic"])
    then:
      found == ["oauth2.providers.generic.token-url must be set, as oauth2.providers lists oauth2-generic (or set " +
                  "oauth2.providers.generic.issuer to find it in the provider's authorisation server metadata)"]
  }

  def "an issuer must be a full URL with no query or fragment"() {
    given:
      genericButton()
      config["oauth2.providers.generic.issuer"] = issuer
    when:
      def found = problems(["oauth2-generic"])
    then:
      found.size() == 1
      found[0].startsWith(expected)
    where:
      issuer                                             | expected
      "idp.kwong-pastry.example.com"                       | "oauth2.providers.generic.issuer is `idp.kwong-pastry.example.com`"
      "https://idp.kwong-pastry.example.com/?tenant=isaan" | "oauth2.providers.generic.issuer (`https://idp.kwong-pastry.example.com/`) can't have a query"
      "https://idp.kwong-pastry.example.com/#uni"          | "oauth2.providers.generic.issuer (`https://idp.kwong-pastry.example.com/`) can't have a query"
  }

  def "keycloak needs its url and realm, or an issuer instead of them"() {
    given:
      config.putAll(["oauth2.providers.keycloak.id": "abu-chicken-kwong", "oauth2.providers.keycloak.secret": "kohn-kaen"])
      config.putAll(extra)
    expect:
      problems(["oauth2-keycloak"]).collect { it.substring(0, it.indexOf(" ")) } == missing
    where:
      extra                                                                        | missing
      [:]                                                                          | ["oauth2.providers.keycloak.url", "oauth2.providers.keycloak.realm"]
      ["oauth2.providers.keycloak.issuer": "https://sso.example.com/realms/omu"]  | []
      ["oauth2.providers.keycloak.issuer": "sso.example.com/realms/omu"]          | ["oauth2.providers.keycloak.issuer"]
      ["oauth2.providers.keycloak.issuer": "http://sso.example.com/realms/omu"]   | ["oauth2.providers.keycloak.issuer"]
      ["oauth2.providers.keycloak.metadata-url": "https://sso.example.com/m.json"] | []
      ["oauth2.providers.keycloak.metadata-url": "sso.example.com/m.json"]        | ["oauth2.providers.keycloak.metadata-url"]
      ["oauth2.providers.keycloak.url": "http://keycloak:8080", "oauth2.providers.keycloak.realm": "omu"] | []
  }

  def "an Admin UI URL may be a path on this server, as the browser is sent to it from here"() {
    given:
      config["oauth2.adminUiUrlSuccess"] = "/"
      config["oauth2.adminUiUrlFailure"] = failure
    expect:
      problems(["oauth2-google"]).empty
    where:
      failure << ["/oauth2-failure", "/#oauth2-failure", "/featurehub/oauth2-failure?lang=th"]
  }

  def "a keycloak or generic client without a secret is a public client, which only warns"() {
    given:
      config.putAll([
        "oauth2.providers.generic.id"                  : "fwend",
        "oauth2.providers.generic.auth-url"            : "https://idp.example.com/authorize",
        "oauth2.providers.generic.token-url"           : "https://idp.example.com/token",
        "oauth2.providers.generic.icon.url"            : "https://kwong-pastry.example.com/icon.png",
        "oauth2.providers.generic.icon.background-color": "0xFFF44336",
        "oauth2.providers.generic.icon.text"           : "Kwong Pastry",
        "oauth2.providers.keycloak.id"                 : "abu-chicken-kwong",
        "oauth2.providers.keycloak.url"                : "https://sso.example.com",
        "oauth2.providers.keycloak.realm"              : "omu",
      ])
      if (secret != null) {
        config["oauth2.providers.generic.secret"] = secret
        config["oauth2.providers.keycloak.secret"] = secret
      }
    when:
      OAuth2ConfigCheck.INSTANCE.check(["oauth2-generic", "oauth2-keycloak"], source())
      def warned = OAuth2ConfigCheck.INSTANCE.warnings(["oauth2-generic", "oauth2-keycloak"], source())
    then:
      noExceptionThrown()
      warned.size() == 2
      warned.any { it.startsWith("oauth2.providers.generic.secret isn't set") }
      warned.any { it.startsWith("oauth2.providers.keycloak.secret isn't set") }
    where:
      secret << [null, ""]
  }

  def "a secret that is set isn't warned about"() {
    expect:
      OAuth2ConfigCheck.INSTANCE.warnings(["oauth2-google"], source()).empty
  }

  def "an issuer or metadata url must be https, unless it is on this machine or http is allowed"() {
    given:
      genericButton()
      config[key] = url
      if (allowed != null) config["oauth2.providers.generic.allow-insecure-metadata"] = allowed
    when:
      def found = problems(["oauth2-generic"])
    then:
      found.size() == (ok ? 0 : 1)
      ok || (found[0].startsWith("$key is http") && found[0].contains("allow-insecure-metadata"))
    where:
      key                                     | url                                | allowed | ok
      "oauth2.providers.generic.issuer"       | "http://idp.kwong.example.com/omu" | null    | false
      "oauth2.providers.generic.metadata-url" | "http://fh_idp:8080/meta.json"     | null    | false
      "oauth2.providers.generic.issuer"       | "http://idp.kwong.example.com/omu" | "false" | false
      "oauth2.providers.generic.issuer"       | "http://idp.kwong.example.com/omu" | "true"  | true
      "oauth2.providers.generic.issuer"       | "http://localhost:8080/omu"        | null    | true
      "oauth2.providers.generic.metadata-url" | "http://127.0.0.1:8080/meta.json"  | null    | true
  }
}
