package io.featurehub.web.security.saml

import jakarta.ws.rs.core.Response
import spock.lang.Specification

import java.security.MessageDigest

class SamlPagesSpec extends Specification {
  static String hash(String text) {
    "sha256-" + Base64.encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-8")))
  }

  static String between(String html, String tag) {
    (html =~ "(?s)<$tag>(.*?)</$tag>")[0][1]
  }

  static String csp(Response response) {
    response.headers.getFirst("Content-Security-Policy").toString()
  }

  def "what the person is asked about, and the response, can't break out of the confirmation page"() {
    when:
      def page = SamlPages.INSTANCE.confirm("https://flags.kwong.example/saml/sample/sso",
        'PHNh"><script>alert(1)</script>', 'to"k<en', '<img src=x onerror=alert(1)> Abu Chicken Kwong',
        'ling@kwong.example"><b>', 'https://flags.kwong.example/?a="b"')
      def html = page.entity.toString()
    then:
      !html.contains("<script>alert")
      !html.contains("<img src=x")
      !html.contains('"><b>')
      html.contains("Sign in to &lt;img src=x onerror=alert(1)&gt; Abu Chicken Kwong?")
      html.contains('value="PHNh&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;"')
      html.contains('value="to&quot;k&lt;en"')
      html.contains('href="https://flags.kwong.example/?a=&quot;b&quot;"')
  }

  def "the confirmation page runs no script, and can't be framed"() {
    when:
      def page = SamlPages.INSTANCE.confirm("https://flags.kwong.example/saml/sample/sso", "PHNh", "token",
        "Kwong Pastry", "ling@kwong.example", "https://flags.kwong.example/")
      def html = page.entity.toString()
    then:
      !html.contains("<script")
      !csp(page).contains("script-src")
      csp(page).contains("default-src 'none'")
      csp(page).contains("frame-ancestors 'none'")
      csp(page).contains("style-src '${hash(between(html, 'style'))}'")
      page.headers.getFirst("X-Frame-Options") == "DENY"
      page.headers.getFirst("Cache-Control") == "no-store"
      page.headers.getFirst("Referrer-Policy") == "same-origin"
  }

  def "the page that posts the response again runs only its own script"() {
    when:
      def page = SamlPages.INSTANCE.repost("https://flags.kwong.example/saml/sample/sso", "PHNh")
      def html = page.entity.toString()
    then:
      csp(page).contains("script-src '${hash(between(html, 'script'))}'")
      csp(page).contains("style-src '${hash(between(html, 'style'))}'")
      csp(page).contains("frame-ancestors 'none'")
      html.contains("<noscript>")
      page.headers.getFirst("Cache-Control") == "no-store"
    and: "the browser says where its post comes from: with no-referrer it would send Origin: null"
      page.headers.getFirst("Referrer-Policy") == "same-origin"
  }
}
