---
type: bugfix
---
When a FeatureHub server is stopped, it now lets requests in progress finish and then runs its shutdown steps, which were previously skipped.
