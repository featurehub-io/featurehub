---
type: improvement
---
Deleting an application or portfolio strategy that live scheduled rollouts use also warns people who can delete it but
can't see any environment. It says that there are some, without saying which, where or how many. For this, the API has
`GET /mr-api/application/{appId}/rollout-strategy/{appStrategyId}/scheduled-rollouts`, and the same for a portfolio
strategy, which need the permission to delete the strategy.
