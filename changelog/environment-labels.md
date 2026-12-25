---
type: feature
---
Portfolios now have environment labels. A portfolio admin or superuser creates them, and an environment can have any
number of its portfolio's labels. A label can say that a new feature's values start locked or unlocked, and retired or
not, in the environments that have it; or it can be there for information only. When an environment's labels disagree,
the stricter wins: locked beats unlocked, and retired beats not retired. Where no label says, a boolean starts locked
and anything else unlocked, as before. Whoever creates a feature gets these starting settings in every environment,
even where they can't lock, unlock or retire. Labels only affect values made after they are set: changing a label, or
an environment's labels, changes no value that exists. Every change to a label is kept in its history.

A label can also record what an AI assistant (MCP) may change in its environments (allow, confirm or deny); this is
stored only for now, and MCP doesn't use it yet. A label can also be "shown as production": an environment with one is a production environment in the API. Each
portfolio has a built-in `production` label (new values start locked, not retired), which an environment created or
updated with `production` set gets. It is kept for compatibility, so it is always shown as production and can't be
removed: a portfolio that doesn't want it simply doesn't give it to any environment. On upgrade, every portfolio with applications gets this label,
and its production environments are given it, so the API's `production` field doesn't change for any environment. A
production environment still without it (one that couldn't be done, or one a server of an older version marked
during an upgrade) is given it on a later start.

New API: `/mr-api/portfolio/{id}/environment-label` (list, create, read, change, remove and history). Only portfolio
admins and superusers may list a label's environments (`includeEnvironments`). Environments
now return their `labels`, and creating or updating an environment can set them with `labels` (a list of label ids),
which takes the place of `production` when both are sent. The older update that takes a whole environment ignores
the `labels` it is sent back, so `production` works there as before.

The `production` field of an environment (when creating, updating or reading one) is now deprecated: use `labels`, and
a label shown as production, instead. It still works. Sending `production: true` for an environment that already has a
label shown as production, as a client that sends back what it read does, now leaves its labels as they are rather
than also giving it the built-in `production` label. One that has no such label (as a server of an older version can
leave a production environment during an upgrade) is given the built-in `production` label. When creating an environment, `production` no longer defaults to `false`:
leaving it out makes the environment a production one only if one of its `labels` is shown as production.

A request that sets a feature's first value with no version is refused as a conflict (409) if the value was made locked
or retired by the environment's labels, and they now say something else of new values: read the value and send its
version. A value with no value, unlocked and not retired, that no one has changed, is still taken. Who last
changed a label is only shown to portfolio admins and superusers.
