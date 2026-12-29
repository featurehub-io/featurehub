---
type: bugfix
---
A feature group saved while a feature in it, which had no value in the group's environment, was being given one already
locked could change what the group gives it. The missing value is now made as the group is saved, so the save waits for
the lock and is then refused. A flag's missing value starts locked, but as nobody locked it, that doesn't refuse the
save. Webhooks and integrations are only told of a value made this way once the save is committed. The feature groups documentation says that
a locked feature can still be taken out of a group and added back with another value.
