---
type: bugfix
---
A feature group saved while a feature in it, which had no value in the group's environment, was being given one already
locked could change what the group gives it. The missing value is now made as the group is saved, so the save waits for
the lock and is then refused. The feature groups documentation says that a locked feature can still be taken out of a
group and added back with another value.
