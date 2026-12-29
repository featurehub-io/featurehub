package io.featurehub.web.security.oauth.providers

import org.glassfish.hk2.api.IterableProvider
import spock.lang.Specification

import java.util.function.Consumer

class OAuth2ProviderManagerSpec extends Specification {
  OAuth2ProviderManager manager

  def setup() {
    System.setProperty("oauth2.redirectUrl", "https://kwong-pastry.example.com/featurehub/oauth/auth")
    def provider = Mock(OAuth2Provider)
    provider.providerName() >> "oauth2-orm"
    provider.requestAuthorizationUrl() >> "https://idp.example.com/authorize?client_id=ling"
    def providers = Stub(IterableProvider)
    providers.forEach(_) >> { Consumer c -> c.accept(provider) }
    manager = new OAuth2ProviderManager(providers)
  }

  def cleanup() {
    System.clearProperty("oauth2.redirectUrl")
  }

  def "the browser is sent to our own login endpoint, next to the callback, not straight to the provider"() {
    expect:
      manager.requestRedirectUrl("oauth2-orm") == "https://kwong-pastry.example.com/featurehub/oauth/login/oauth2-orm"
  }

  def "a trailing slash on the callback url still sends the browser to the login endpoint next to it"() {
    given:
      System.setProperty("oauth2.redirectUrl", "https://kwong-pastry.example.com/featurehub/oauth/auth/")
      def provider = Mock(OAuth2Provider)
      provider.providerName() >> "oauth2-orm"
      def providers = Stub(IterableProvider)
      providers.forEach(_) >> { Consumer c -> c.accept(provider) }
    expect:
      new OAuth2ProviderManager(providers).requestRedirectUrl("oauth2-orm") ==
        "https://kwong-pastry.example.com/featurehub/oauth/login/oauth2-orm"
  }

  def "an unknown provider has no redirect url"() {
    expect:
      manager.requestRedirectUrl("oauth2-chago") == null
      manager.authorizationUrl("oauth2-chago", "oauth2-chago;x") == null
  }

  def "the provider's authorization url carries the encoded state"() {
    expect:
      manager.authorizationUrl("oauth2-orm", "oauth2-orm;abc-123_x") ==
        "https://idp.example.com/authorize?client_id=ling&state=oauth2-orm%3Babc-123_x"
  }

  def "the provider is found from the state"() {
    expect:
      manager.getProviderFromState("oauth2-orm;abc")?.providerName() == "oauth2-orm"
      manager.getProviderFromState("abc") == null
  }

  def "a fresh login asks the provider to authenticate again"() {
    expect:
      manager.authorizationUrl("oauth2-orm", "oauth2-orm;abc", true) ==
        "https://idp.example.com/authorize?client_id=ling&state=oauth2-orm%3Babc&prompt=login&max_age=0"
  }

  def "a login that carries on something waiting starts at our login endpoint, saying what is waiting"() {
    expect:
      manager.continuingLoginUrl("oauth2-orm", "pending 1&2") ==
        "https://kwong-pastry.example.com/featurehub/oauth/login/oauth2-orm?continue=pending+1%262"
      manager.continuingLoginUrl("oauth2-chago", "x") == null
  }
}
