---
type: bugfix
---
The strategy editor no longer saves a boolean rule with both `true` and `false`, which changing the type of a text rule could
leave it with. Such a rule used only one of them. It now asks you to keep one.
