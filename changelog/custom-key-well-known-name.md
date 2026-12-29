---
type: bugfix
---
In the strategy editor, a custom key that starts with the name of a preset rule, such as `country_code`, can be typed. A
custom key that is the name of one, such as `country`, becomes that rule when you leave the field or press Enter, with the
type and conditions its button gives. Values you had already added are kept, and any the rule can't have must be removed
before you can save.
A value you typed but didn't add is now saved with the rule, whatever its type, rather than lost without a word. One that
isn't valid stops the save and says why.
