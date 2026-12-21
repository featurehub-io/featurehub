package io.featurehub.mr

import io.featurehub.mr.model.Person
import io.featurehub.mr.resources.ApiKeysScreenConfig
import io.featurehub.mr.resources.NoApiKeysScreenConfig
import jakarta.inject.Singleton
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.jersey.internal.inject.AbstractBinder
import org.glassfish.jersey.internal.inject.Injections
import spock.lang.Specification

/**
 * An app that includes the Management Repository can bind its own settings for the API Keys screen.
 */
class ApiKeysScreenConfigBindingSpec extends Specification {
  static class KwongApiKeysScreenConfig implements ApiKeysScreenConfig {
    @Override
    Map<String, Object> config(UUID portfolioId, UUID applicationId, Person person) {
      return [chago: true]
    }
  }

  def hostBinder = new AbstractBinder() {
    @Override
    protected void configure() {
      bind(KwongApiKeysScreenConfig).to(ApiKeysScreenConfig).in(Singleton)
    }
  }

  private List<AbstractBinder> featureBinders() {
    def registered = []
    def context = Mock(FeatureContext)
    context.register(_ as Class) >> { args -> context }
    context.register(_ as Object) >> { args -> registered << args[0]; context }
    new ManagementRepositoryFeature().configure(context)
    return registered.findAll { it instanceof AbstractBinder }
  }

  private static ApiKeysScreenConfig bound(List<AbstractBinder> binders) {
    def injection = Injections.createInjectionManager()
    try {
      binders.each { injection.register(it) }
      injection.completeRegistration()
      return injection.getInstance(ApiKeysScreenConfig)
    } finally {
      injection.shutdown()
    }
  }

  def "a host's settings are used, bound before or after the feature's own"() {
    expect:
      bound([hostBinder] + featureBinders()) instanceof KwongApiKeysScreenConfig
      bound(featureBinders() + [hostBinder]) instanceof KwongApiKeysScreenConfig
  }

  def "with no host settings there are none"() {
    expect:
      bound(featureBinders()) instanceof NoApiKeysScreenConfig
  }
}
