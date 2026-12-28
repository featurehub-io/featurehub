---
type: bugfix
---
The Site Configuration settings for search robots and for redirecting requests with a bad Host header are gone: nothing ever used them, so nothing changes without them. A stored value for a system setting that no longer exists doesn't stop the System Config page from loading.
