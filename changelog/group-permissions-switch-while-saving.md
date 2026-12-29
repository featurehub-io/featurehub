---
type: bugfix
---
On the Group permissions and Service account permissions pages, choosing another group or service account while an
update was still being saved could show the first one's permissions under the second one's name, so the next update
could give someone the wrong permissions. The page now always shows the one that is chosen.
