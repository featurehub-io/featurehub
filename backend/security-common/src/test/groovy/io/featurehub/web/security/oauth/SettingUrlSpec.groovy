package io.featurehub.web.security.oauth

import spock.lang.Specification

class SettingUrlSpec extends Specification {
  def "a full http or https URL is accepted, whatever its host is called"() {
    expect:
      SettingUrl.problem("oauth2.redirectUrl", url) == null
    where:
      url << ["https://kwong-pastry.example.com/oauth/auth", " https://kwong-pastry.example.com ",
              "http://fh_keycloak:8080/realms/isaan", "http://feature_hub/oauth/auth", "HTTPS://ormkorn.example.com",
              "http://[::1]:8085/", "http://10.0.0.1:8085", "https://ling:juad@idp.example.com/token?api_key=tofu"]
  }

  def "anything else says what is wrong"() {
    expect:
      SettingUrl.problem("oauth2.redirectUrl", url) == message
    where:
      url                       | message
      null                      | "oauth2.redirectUrl must be set"
      "  "                      | "oauth2.redirectUrl must be set"
      "/oauth/auth"             | "oauth2.redirectUrl is `/oauth/auth`, which must be a full http:// or https:// URL, with a host"
      "keycloak:8080"           | "oauth2.redirectUrl is `keycloak:8080`, which must be a full http:// or https:// URL, with a host"
      "ftp://kwong.example.com" | "oauth2.redirectUrl is `ftp://kwong.example.com`, which must be a full http:// or https:// URL, with a host"
      "http:///oauth/auth"      | "oauth2.redirectUrl is `http:///oauth/auth`, which must be a full http:// or https:// URL, with a host"
      "http://:8085/"           | "oauth2.redirectUrl is `http://:8085/`, which must be a full http:// or https:// URL, with a host"
      "https://kwong pastry/"   | "oauth2.redirectUrl is `https://kwong pastry/`, which isn't a URL: Illegal character in authority at character 14"
  }

  def "a port nothing can listen on is refused"() {
    expect:
      SettingUrl.problem("oauth2.providers.generic.token-url", url) == message
    where:
      url                                               | message
      "http://idp.example.com:999999999999/token"       | "oauth2.providers.generic.token-url is `http://idp.example.com:999999999999/token`, which must have a port from 1 to 65535"
      "https://idp.example.com:65536"                   | "oauth2.providers.generic.token-url is `https://idp.example.com:65536`, which must have a port from 1 to 65535"
      "http://fh_keycloak:0/token"                      | "oauth2.providers.generic.token-url is `http://fh_keycloak:0/token`, which must have a port from 1 to 65535"
      "http://[::1]:70000/token"                        | "oauth2.providers.generic.token-url is `http://[::1]:70000/token`, which must have a port from 1 to 65535"
      "http://ling:tofu@idp.example.com:70000/token"    | "oauth2.providers.generic.token-url must have a port from 1 to 65535"
      "http://idp.example.com:65535/token"              | null
      "http://idp.example.com:1/token"                  | null
      "http://idp.example.com:0008080/token"            | null
      "http://idp.example.com:/token"                   | null
  }

  def "an IPv6 address may name its network interface"() {
    expect:
      SettingUrl.problem("oauth2.providers.generic.token-url", url) == null
    where:
      url << ["http://[fe80::1%eth0]:8080/token", "http://[fe80::1%25eth0]:8080/token", "http://[fe80::1%2]/token",
              "http://[fe80::1%br_isaan.10]/token"]
  }

  def "a URL that may hold a credential isn't repeated"() {
    when:
      def problem = SettingUrl.problem("oauth2.providers.generic.token-url", url)
    then:
      problem.startsWith("oauth2.providers.generic.token-url ")
      !problem.contains("tofu")
    where:
      url << ["https://idp example.com/token?api_key=tofu", "ftp://idp.example.com/token?api_key=tofu",
              "ftp://ling:tofu@idp.example.com/token", "https://ling:tofu@idp example.com/token",
              "idp.example.com/token#tofu"]
  }

  def "a URL is logged without its user info, query or fragment"() {
    expect:
      SettingUrl.forLog(url) == logged
    where:
      url                                                          | logged
      "https://ling:tofu@idp.example.com:8443/token?api_key=tofu#x" | "https://idp.example.com:8443/token"
      "http://fh_keycloak:8080/token"                              | "http://fh_keycloak:8080/token"
      "https://idp example.com/token?api_key=tofu"                 | "(not a URL)"
      null                                                         | "(not a URL)"
  }

  def "a page may be a path on this server, but not anything else that isn't a full URL"() {
    expect:
      SettingUrl.pageProblem("oauth2.adminUiUrlFailure", url) == problem
    where:
      url                                | problem
      "/oauth2-failure"                  | null
      "https://omu.example.com/failure"  | null
      null                               | "oauth2.adminUiUrlFailure must be set"
      "omu.example.com/failure"          | "oauth2.adminUiUrlFailure is `omu.example.com/failure`, which must be a full http:// or https:// URL, with a host, or a path starting with /"
      "/oauth2 failure"                  | "oauth2.adminUiUrlFailure isn't a URL: Illegal character in path at character 8"
  }

  def "a page that starts with // or /\\ is refused, as a browser takes it as another host"() {
    expect:
      SettingUrl.pageProblem("oauth2.adminUiUrlFailure", url) ==
        "oauth2.adminUiUrlFailure is `${url.trim()}`, which is another host to a browser: give a full http:// or https:// URL, or a path starting with a single /"
    where:
      url << ["//chago.example.com/failure", " //chago.example.com/failure", "/\\chago.example.com/failure", "///failure"]
  }

  def "only plain http to another machine is insecure"() {
    expect:
      SettingUrl.insecure(url) == insecure
    where:
      url                                  | insecure
      "https://idp.example.com/token"      | false
      "http://idp.example.com/token"       | true
      "HTTP://idp.example.com/token"       | true
      "http://fh_keycloak:8080/token"      | true
      "http://localhost:8080/token"        | false
      "http://omu.localhost/token"         | false
      "http://127.0.0.1:8080/token"        | false
      "http://[::1]:8080/token"            | false
      "http://localhost.example.com/token" | true
      "http://127.0.0.1.example.com/token" | true
      "http://localhost@example.com/token" | true
  }
}
