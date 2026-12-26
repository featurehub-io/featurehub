---
type: feature
---
Scheduled rollouts can be created and controlled in the Admin UI, on the new Scheduled Rollouts page. Choose the features to change, set what changes at each time in a grid (or fill in a percentage ramp in one go), then play or drag through a preview of what each feature will serve after every point before you enable it.

The list can be sorted by name, status, last update or next change. Any scheduled rollout can be opened read-only, to watch it move on and to go back and forth through its past and future points, or copied as a new draft.

The feature values of an environment (`GET /mr-api/features/{eid}`) now include what each feature group gives them, as the features of an application already did.
