---
type: feature
---
API: a scheduled rollout can be copied to another environment of its application, or again in its own.
`POST /mr-api/scheduled-rollout/{id}/copy/preview` says what the copy would have, what would be left out and why, and
which strategies and feature groups it needs you to match, with whether their names and rules are the same.
`POST /mr-api/scheduled-rollout/{id}/copy` makes the copy, as a draft that remembers what it was copied from.
