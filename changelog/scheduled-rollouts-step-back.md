---
type: feature
---
A scheduled rollout can be **stepped back** to an earlier point, or to before it started (API only for now). What it
changed since then is put back, except where someone has changed the same thing themselves, which is left alone unless
you ask for it to be overwritten, and in features that have been archived. Once such a feature is restored, stepping back to the same point again puts it back too. The scheduled rollout is then paused, so its later points can be changed before it is resumed.
