---
type: security
---
A rollout strategy's regular expression is also refused when small repetition counts add up to one that can take
exponential time, such as `^(?:(?:ab|ab){10}){3}$`. Until now only a single count above 10 was seen.
