---
type: security
---
Upgrading now turns off every saved rollout strategy with a rule whose regular expression could take too long to check:
feature value strategies, feature group strategies, and application and portfolio strategies. These are the patterns
that are now refused when saved. A turned-off strategy is no longer sent to the SDKs or used by Edge, so check the
affected features after the upgrade. Each strategy that was turned off shows in the Admin UI's notifications for the
person who last changed it, for its portfolio's admins and for the superusers. The notice names the strategy, where it
is and the pattern, and links to where it can be changed. Fix the pattern, then turn the strategy on again through
the Management API (`disabled: false`), as the Admin UI has no switch for it yet. A
strategy whose saved pattern is slow can no longer be turned on, or kept on, until the pattern is changed.

Disabled feature value and feature group strategies are now left out of what is sent to the SDKs, as disabled
application and portfolio strategies already were. Editing a disabled feature value or feature group strategy in the
Admin UI no longer turns it back on, and turning an application or portfolio strategy off or on now updates the
features that use it straight away.
