---
type: bugfix
---
A scheduled rollout's history keeps up while it is open, such as when a retry changes nothing. A step back that failed, or
whose server stopped, says that not everything was undone rather than that it finished.
