---
type: feature
---
Portfolios have environment policies, and each environment has one of its portfolio's policies or none. Portfolio admins
and superusers manage them under Portfolio Settings, Environment policies. A policy says:
- whether a new feature's values start locked, and whether they start retired, whatever the feature's type
- whether AI assistants (MCP) can make changes in the environment. Where they can't, that applies whoever connected them,
  superusers included, and they can still read whatever the person can
- whether deleting it shows a strong warning
- whether the environment is a production one in the API (`legacyProduction`)
- which colour it is shown in

In an environment with no policy, a new value starts unlocked and available (not retired). **A new boolean feature therefore no
longer starts locked everywhere: only where the environment's policy locks new values.** No value that exists changes.
Whoever creates a feature gets these starting settings in every environment, even where they can't lock, unlock or retire.

A new portfolio starts with three policies, which can be changed: `dev` (new values start unlocked), `test` (locked) and
`production` (locked, no changes by AI assistants, production in the API). On upgrade, every portfolio gets the same three, and its
production environments get the `production` one, so the API's `production` field stays as it was. Other environments
have no policy until someone chooses one. The original `production` policy can be renamed and changed, but not removed.

New API: `/mr-api/portfolio/{id}/environment-policy` (list, create, read, change, remove and history). Removing a policy
can name a `replacementId` for the environments that have it. Environments return their `policy`; set it with
`policyId`, or remove it with `removePolicy`. An environment's `production` field still works, but is deprecated.
The older update that takes a whole environment ignores the `policy` it is sent back, so `production` works there as
before. When creating an environment, leaving `production` out no longer means `false`: its policy decides. Every change to
a policy is kept in its history, and who last changed one is only shown to portfolio admins and superusers.

A request that sets a feature's first value with no version is refused as a conflict (409) if the environment's policy
made the value locked or retired, and now says something else of new values: read the value and send its version.
