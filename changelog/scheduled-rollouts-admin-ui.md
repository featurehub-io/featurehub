---
type: feature
---
Scheduled rollouts can be created and controlled in the Admin UI, on the new Scheduled Rollouts page. Choose the features to change, set what changes at each time in a grid (or fill in a percentage ramp in one go), then play or drag through a preview of what each feature will serve after every point before you enable it.

The feature values of an environment (`GET /mr-api/features/{eid}`) now include what each feature group gives them, as the features of an application already did.
