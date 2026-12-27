---
type: bugfix
---
On **Oracle**, creating a feature or saving a feature value no longer fails with `ORA-22848`, nor does changing or listing feature groups, nor reading an environment as someone who isn't a superuser. The same goes for Edge running directly against the database, when an SDK changes a feature's value or a service account with feature filters reads extended data. People who aren't superusers are also given the API keys of the environments they can read, and an application's summary says correctly whether any group or service account has permissions.
