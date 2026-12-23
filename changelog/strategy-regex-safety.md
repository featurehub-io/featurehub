---
type: security
---
Rollout strategy rules with a regular expression that could take a very long time to check (such as `(a+)+`,
`(a|aa)+` or `a{5000}`, or one over 1000 characters) are now refused when saved, in feature values, feature groups,
and application and portfolio strategies, as every SDK runs these expressions when evaluating a feature. The check
catches the known slow forms, but it is a safeguard and can miss some slow patterns. The Admin UI explains why the rule was refused.
A pattern that isn't valid in Java's dialect (such as an unescaped `{` in `^user-{id}$`, or Python's `(?P<n>...)`),
which some SDKs accepted, is now refused too. Rules saved earlier keep working until their pattern is changed, including
where Edge evaluates them for server-evaluated keys, so review any slow pattern saved before. This adds the `attr_val_unsafe_regex` strategy
violation to the Management API (1.3.3), and a `422` from creating or updating an application or portfolio strategy,
or a feature group, with such a rule.
