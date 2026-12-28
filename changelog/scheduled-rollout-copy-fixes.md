---
type: bugfix
---
Copying scheduled rollouts:

- a strategy in a feature group can be matched whether its id is sent in upper or lower case;
- the choices for a feature group are for the strategy of it that is published;
- pulling to a copy that is unlinked at the same moment says that it isn't linked any more;
- listing copies checks who can see each original's environment once, not once for each copy;
- the API no longer says that looking at what a copy would have can be refused with a 409.
