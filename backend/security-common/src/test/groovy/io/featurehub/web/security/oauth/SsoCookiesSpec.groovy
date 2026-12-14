package io.featurehub.web.security.oauth

import spock.lang.Specification

class SsoCookiesSpec extends Specification {
  def cleanup() {
    System.clearProperty(SsoCookies.HTTPS_ONLY_CONFIG)
  }

  def "without configuration a cookie is Secure exactly when its url is https"() {
    expect:
      SsoCookies.secure(url) == secure
    where:
      url                              | secure
      "https://kwong-pastry.example.com/" | true
      "HTTPS://kwong-pastry.example.com/" | true
      " https://ling.example.com"      | true
      "http://localhost:8085/"         | false
      "/relative"                      | false
      null                             | false
  }

  def "an explicit setting always wins"() {
    given:
      System.setProperty(SsoCookies.HTTPS_ONLY_CONFIG, configured)
    expect:
      SsoCookies.secure(url) == secure
    where:
      configured | url                      | secure
      "true"     | "http://localhost:8085/" | true
      "false"    | "https://ling.example.com/" | false
      " "        | "https://ling.example.com/" | true
  }
}
