package io.featurehub.mr.resources

import io.featurehub.db.api.PortfolioRolloutStrategyApi
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.mr.api.PortfolioRolloutStrategyServiceDelegate
import io.featurehub.mr.model.CreatePortfolioRolloutStrategy
import io.featurehub.mr.model.UpdatePortfolioRolloutStrategy
import io.featurehub.mr.utils.PortfolioAuthUtils
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class PortfolioRolloutStrategyUnsafeRegexSpec extends Specification {
  PortfolioRolloutStrategyApi api = Mock()
  PortfolioAuthUtils authUtils = Mock()
  SecurityContext ctx = Mock()
  UUID portfolioId = UUID.randomUUID()
  UUID ling = UUID.randomUUID()
  PortfolioRolloutStrategyResource resource = new PortfolioRolloutStrategyResource(api, Mock(RolloutStrategyValidator), authUtils)

  def setup() {
    authUtils.portfolioStrategyCreateOrEdit(ctx, portfolioId) >> ling
  }

  def "a strategy refused for an unsafe regular expression is a 422 that names the rule, when created"() {
    when:
      resource.createPortfolioStrategy(portfolioId, new CreatePortfolioRolloutStrategy().name('isaan'),
        new PortfolioRolloutStrategyServiceDelegate.CreatePortfolioStrategyHolder(), ctx)
    then:
      1 * api.createStrategy(portfolioId, _, ling, _) >> { throw new RolloutStrategyValidator.UnsafeRegexException(['kwong']) }
      def e = thrown(WebApplicationException)
      e.response.status == 422
      e.response.entity.toString().contains('kwong')
  }

  def "and when updated"() {
    given:
      def strategyId = UUID.randomUUID()
    when:
      resource.updatePortfolioStrategy(portfolioId, strategyId, new UpdatePortfolioRolloutStrategy(),
        new PortfolioRolloutStrategyServiceDelegate.UpdatePortfolioStrategyHolder(), ctx)
    then:
      1 * api.updateStrategy(portfolioId, strategyId, _, ling, _) >> { throw new RolloutStrategyValidator.UnsafeRegexException(['kwong']) }
      def e = thrown(WebApplicationException)
      e.response.status == 422
  }
}
