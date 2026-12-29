---
type: improvement
---
The scheduled rollout viewer:

- says a later point would change a value again only if the rollout is scheduled or running, or would if it were resumed;
- no longer says a value has been changed since when a step back left it as a later point set it;
- checks a point can be stepped back to before pausing a rollout or opening the step back, and says when it can't;
- says how long ago it was checked in minutes and hours, not only seconds;
- shows the lock a finished rollout left at each of its points, even when the feature was locked or unlocked later;
- compares what a value is with what the rollout set, so an empty text and the text "(empty)" are told apart, and names
  the later point that changes that value or percentage, not one that changes something else;
- never replaces what it shows with an older answer.

Stop stepping back turns the other controls off while it stops.
