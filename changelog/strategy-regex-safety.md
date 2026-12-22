---
type: security
---
Rollout strategy rules with a regular expression that could take a very long time to check (such as `(a+)+` or
`(a|aa)+`, or one over 1000 characters) are now refused when saved, as every SDK runs these expressions when
evaluating a feature. The Admin UI explains why the rule was refused. Rules saved earlier keep working until their
pattern is changed. This adds the `attr_val_unsafe_regex` strategy violation to the Management API (1.3.3).
