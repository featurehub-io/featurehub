---
type: security
---
Rollout strategy rules with a regular expression that could take a very long time to check (such as `(a+)+`,
`(a|aa)+` or `a{5000}`, or one over 1000 characters) are now refused when saved, in feature values, feature groups,
and application and portfolio strategies, as every SDK runs these expressions when evaluating a feature. The check
catches the known slow forms, but it is a safeguard and can miss some slow patterns. The Admin UI explains why the rule was refused.
A pattern that isn't valid in JavaScript (such as one with `(?i)`, `a++`, `(?>...)` or Python's `(?P<n>...)`) is now
refused too. So is a look-behind Edge would get wrong, with an unlimited repetition next to a `|` or another
repetition of a varying count, such as `(?<=a|bc+)` or `(?<=[a-z]{1,3}[a-z]*)`, and a back reference to a group in a
look-behind that can vary in length, such as `(?<=(\w+))-\1`. Rules saved earlier with a slow pattern are turned off on
upgrade (see the entry on disabling them). One saved earlier with a pattern that only isn't JavaScript is kept, as it never
matches, and its strategy can still be updated until the pattern is changed. This adds the `attr_val_unsafe_regex` strategy
violation to the Management API (1.3.3), and a `422` from creating or updating an application or portfolio strategy,
or a feature group, with such a rule.
