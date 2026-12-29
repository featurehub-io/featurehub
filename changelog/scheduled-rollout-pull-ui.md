---
type: feature
---
Admin UI: a copy of a scheduled rollout can take the changes made to the one it was copied from. The list and its page
say when there are some. Before anything is pulled, a review shows what each point will do, what can't be pulled and why,
and asks which strategy each new one is. Changes can also be skipped, and a copy can be unlinked for good. A scheduled
rollout's page also lists its copies.
Pulling to one that is running pauses it in the same step, and leaves it running if the changes can't be pulled. In the
API that is `pause` in `POST /mr-api/scheduled-rollout/{id}/pull`.
