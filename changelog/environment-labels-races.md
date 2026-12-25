---
type: bugfix
---
Environment changes made at the same moment as a change to one of the environment's labels no longer leave it wrong:
- Saying an environment is not a production one, while one of its labels is made information only, now keeps that
  label: only the labels still shown as production are taken off.
- Saying an environment is a production one, while the label that made it one is made information only, is now refused
  as a conflict, rather than saving it as not a production one: read the environment again.
- A new environment's feature values now start as a label it is given while they are being made says (locked or
  retired, say).
- Creating or changing an environment while one of its labels is added or removed now returns the environment as it is
  stored: its labels, `production` and version agree.
