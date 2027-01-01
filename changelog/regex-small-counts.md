---
type: security
---
A rollout strategy's regular expression is also refused when small repetition counts add up to one that can take
exponential time, such as `^(?:(?:ab|ab){10}){3}$`. Until now only a single count above 10 was seen. So is one that
repeats a group which can match the same text in two ways, though something else ends each repetition, such as
`^(?:(?:ab|ab)c)+$` or `^(?:a?a?c)+$`.
