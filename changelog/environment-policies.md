---
type: feature
---
Environment policies replace the environment labels described in other entries for this release, which were never
released. A portfolio has policies, and each of its environments has one of them or none. A policy says:
- whether a new feature's values start locked, and whether they start retired, whatever the feature's type
- whether AI assistants (MCP) can make changes in the environment. Where they can't, that applies whoever connected them,
  superusers included, and they can still read whatever the person can. This replaces the `mcp.production-writes` setting, which was never released
- whether deleting it shows a strong warning
- whether the environment is a production one in the API (`legacyProduction`)
- which colour it is shown in

In an environment with no policy, a new value starts unlocked and available (not retired). **A new boolean feature therefore no
longer starts locked everywhere: only where the environment's policy locks new values.** No value that exists changes.

A new portfolio starts with three policies, which can be changed: `dev` (new values start unlocked), `test` (locked) and
`production` (locked, no changes by AI assistants, production in the API). On upgrade, every portfolio gets the same three, and its
production environments get the `production` one, so the API's `production` field stays as it was. Other environments
have no policy until someone chooses one. The original `production` policy can be renamed and changed, but not removed.

New API: `/mr-api/portfolio/{id}/environment-policy` (list, create, read, change, remove and history). Removing a policy
can name a `replacementId` for the environments that have it. Environments return their `policy`; set it with
`policyId`, or remove it with `removePolicy`. An environment's `production` field still works, but is deprecated.
