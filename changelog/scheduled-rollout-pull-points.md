---
type: bugfix
---
Pulling changes to a copy of a scheduled rollout matches the right points when points were added, removed and moved in
the same change to the original: the Admin UI now says which point each one was, as other callers of the API can with
`points`. A new point is no longer suggested for a time that has gone by, or for before a point that has been applied.
What is pulled is at the times that were reviewed, however long the review took: callers of the API send the preview's
`previewedAt` for that.
