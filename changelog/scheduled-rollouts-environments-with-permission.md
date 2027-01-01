---
type: bugfix
---
The Scheduled Rollouts page only offers the environments you have a role in. Before, it offered every environment of
the application, and choosing one you have no role in showed "The requested resource was not found" with a button for
a new scheduled rollout. Someone with only an application role now sees that there are no environments for them.
