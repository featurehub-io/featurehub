---
type: security
---
A rollout strategy's regular expression is also refused when it can match the same text in two ways many times in a row,
such as `^(?:a?a?c){10}(?:a?a?c){10}$`, which can take exponential time. A list whose items have two fixed lengths, such as
`^(?:(?:[0-9a-f]{24}|[0-9a-f]{32}),)+$`, is no longer refused.
