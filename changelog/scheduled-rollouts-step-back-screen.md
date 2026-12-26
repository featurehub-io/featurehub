---
type: feature
---
A scheduled rollout can be **stepped back** in the Admin UI, from its actions menu. A running one is paused first. You drag a handle back along its timeline, to an earlier point or to before it started, and a table shows what each value is now, what it was at that point, and what would happen to it. A value that someone has changed since is kept unless you choose to overwrite it, and says who changed it and when. A locked feature is only changed if you choose to unlock it. Stepping back to the start can cancel the scheduled rollout as well.

In the API, `overwriteConflicts` of a step back now lists each part to overwrite, by its `targetId` and `field`, rather than whole feature values. The preview of a step back now:
- has `changedBy` and `changedAt` on each part that someone has changed since, in place of `changedSinceBy` and `changedSinceVersion` on the feature value;
- always has the lock of a feature value that would change;
- says whether a feature value has to be unlocked to overwrite what was changed, as `needsUnlockToOverwrite`.
