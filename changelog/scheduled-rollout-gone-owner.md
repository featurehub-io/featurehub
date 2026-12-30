---
type: bugfix
---
A scheduled rollout only says that its owner has left while it is a draft or live, not once it has completed or been
cancelled. The list of scheduled rollouts with problems (`/mr-api/scheduled-rollouts/problems`) now includes drafts whose
owner has left, as their own pages already said.
