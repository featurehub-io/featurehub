---
type: improvement
---
A locked feature's value in a **feature group** can no longer be changed through the API, as was already so in the Admin UI: it is
refused with a 409 that names the features, and nothing in the request is applied. Unlock the feature first. The
group's strategy, name, order and which features are in it can still be changed while features in it are locked. That
includes taking a locked feature out of a group, or adding it to one with a value.
