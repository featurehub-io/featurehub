---
type: feature
---
API: a copy of a scheduled rollout can take the changes made to its original since.
`GET /mr-api/scheduled-rollout/{id}/links` says what it was copied from, what copies there are of it, and which of them
have changes to pull. `GET /mr-api/scheduled-rollout/{id}/pull` says what pulling them would do, and `POST` pulls them.
Points that have been applied never change, and the copy keeps its own name, people, times and choices of what to unlock.
`POST /mr-api/scheduled-rollout/{id}/pull/skip` leaves the changes until there are more, and
`POST /mr-api/scheduled-rollout/{id}/unlink` ends the link.
