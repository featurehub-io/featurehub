---
type: feature
---
A scheduled rollout can be **stepped back** in the Admin UI, from its actions menu: to an earlier point, to before its first point, or to before its first point and then cancelled. A running one is paused first. Before anything is undone, it shows what would change in each feature. Changes that other people have made since are kept unless you choose to overwrite them, and features that are locked are only changed if you choose to unlock them.

The preview of a step back (`POST /mr-api/scheduled-rollout/{id}/step-back/preview`) now also says whether a feature value has to be unlocked to overwrite what someone has changed in it since, as `needsUnlockToOverwrite`.
