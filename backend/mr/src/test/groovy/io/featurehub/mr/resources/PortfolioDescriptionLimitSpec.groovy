package io.featurehub.mr.resources

import io.featurehub.jersey.config.JacksonObjectProvider
import io.featurehub.mr.api.PortfolioServiceDelegate
import io.featurehub.mr.api.PortfolioServiceDelegator
import io.featurehub.mr.model.Portfolio
import org.glassfish.jersey.internal.MapPropertiesDelegate
import org.glassfish.jersey.internal.inject.AbstractBinder
import org.glassfish.jersey.server.ApplicationHandler
import org.glassfish.jersey.server.ContainerRequest
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification
import spock.lang.Unroll

/**
 * fh_portfolio.description holds 255 characters, so anything longer has to be refused before it gets to the database.
 * The requests go through Jersey, as it is what checks them against the limits in the API.
 */
class PortfolioDescriptionLimitSpec extends Specification {
  PortfolioServiceDelegate portfolios = Mock()
  ApplicationHandler server

  def setup() {
    def delegate = portfolios
    server = new ApplicationHandler(new ResourceConfig()
      .register(JacksonObjectProvider)
      .register(PortfolioServiceDelegator)
      .register(new AbstractBinder() {
        @Override
        protected void configure() {
          bind(delegate).to(PortfolioServiceDelegate)
        }
      }))
  }

  private int send(String method, Map body) {
    def request = new ContainerRequest(URI.create("http://localhost/"), URI.create("http://localhost/mr-api/portfolio"),
      method, null, new MapPropertiesDelegate(), null)
    request.header("Content-Type", "application/json")
    request.header("Accept", "application/json")
    request.entityStream = new ByteArrayInputStream(JacksonObjectProvider.mapper.writeValueAsBytes(body))
    return server.apply(request).get().status
  }

  @Unroll
  def "a new portfolio with a description of #length characters is answered with #status"() {
    when:
      def answer = send("POST", [name: "kwong pastry", description: "k" * length])
    then:
      answer == status
      calls * portfolios.createPortfolio({ it.description.length() == length }, _, _) >> new Portfolio()
      0 * portfolios._
    where:
      length | status | calls
      255    | 200    | 1
      256    | 400    | 0
  }

  @Unroll
  def "a portfolio given a description of #length characters is answered with #status"() {
    when:
      def answer = send("PUT", [id: UUID.randomUUID(), name: "kwong pastry", version: 1, description: "k" * length])
    then:
      answer == status
      calls * portfolios.updatePortfolioOnOrganisation({ it.description.length() == length }, _, _) >> new Portfolio()
      0 * portfolios._
    where:
      length | status | calls
      255    | 200    | 1
      256    | 400    | 0
  }
}
