---
type: feature
---
**Copy strategies between environments.** The new Copy strategies page in the Admin UI copies the strategies of several
features from one environment to one or more others. You search for the features (by name, key, strategy, feature group
or feature filter) and add them, set the value and percentage each strategy gives in each environment, and review what would change, and
whether anyone would see a change, before anything is copied.
- Who a strategy is for is copied exactly. New strategies start with the value everyone gets now, at 0%, unless you
  choose otherwise.
- A feature group is copied only when all of its features are chosen, and only if you choose to create it.
- If an environment has another strategy or feature group of the same name, you choose to keep that one, or to add yours as well.
  Nothing is replaced.
- A locked feature is left out unless you choose to unlock it for the copy, and is locked again afterwards.
- Each environment is copied to completely, or not at all.

New API: `POST /mr-api/environment/{eid}/copy-strategies`, which copies to the environment `eid`. The server says it has it with the capability
`copy-strategies`.

Making the Admin UI's window narrow no longer starts the page again, which lost anything on it that hadn't been saved.

A strategy set on one feature, not shared, is now called an Inline strategy on the Features page as well. It was called a
Feature strategy.
