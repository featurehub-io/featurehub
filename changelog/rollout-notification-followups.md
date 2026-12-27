---
type: bugfix
---
Opening a scheduled rollout from its notification waits for an application that is slow to load, rather than saying that
it can't be opened and then switching to it anyway. One that couldn't be looked up, such as when the server didn't
answer, asks you to try again rather than saying it may have been deleted. A scheduled rollout that was stepped back and
then cancelled no longer says that a value the step back left as it was has been changed since.
