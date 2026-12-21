---
type: bugfix
---
Updating all of an environment's features at once now needs the same roles as updating them one at a time: someone who can't change anything in the environment is refused. Creating a feature value that is retired or has strategies needs `CHANGE_VALUE`, however it is created. A change that isn't allowed is refused (403, or 409 if the value is locked) where it was sometimes ignored. An update in which a value has the same application strategy twice is refused (412), as it is when updating one value.
