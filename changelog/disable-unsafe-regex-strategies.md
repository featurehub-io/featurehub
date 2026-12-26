---
type: security
---
Upgrading now turns off every saved rollout strategy with a rule whose regular expression could take too long to check:
feature value strategies, feature group strategies, and application and portfolio strategies. These are the slow
patterns that are now refused when saved, so a rule saved earlier with one no longer keeps working until its pattern is
changed. A pattern refused only because it isn't a JavaScript regular expression is left alone, as it never matches, so
its strategy stays on, as does one refused for another reason that isn't slow, such as a look-behind Edge can't run. A
turned-off strategy is no longer sent to the SDKs or used by Edge, so check the
affected features after the upgrade. Each strategy that was turned off shows in the Admin UI's notifications (except a
feature group's second or later strategy, which was never served) for the
person who last changed it, if they are still in one of its portfolio's groups (a feature group doesn't record who did,
so for one, only the others), for its portfolio's
admins and for the superusers. The notice names the strategy, where it is and the pattern. For an application or
portfolio strategy or a feature group, it links to where it can be changed; a feature value's strategy is changed in the
feature's value editor. Fix the pattern, then turn the strategy on again through
the Management API (`disabled: false`), as the Admin UI has no switch for it yet: it marks a strategy that is turned
off, in the strategy lists and its editor. The check runs again each time FeatureHub starts, for a strategy that couldn't
be turned off, or that an older server turned on again during a rolling upgrade. A
strategy whose saved pattern is slow can no longer be turned on, or kept on, until the pattern is changed.

A repeated back reference to a group that has always matched something by then, as in `^(ab)\1{2}$`, is no longer
refused as slow, nor turned off on upgrade.

Slack is now sent a message when a change to an application or portfolio strategy changes a feature: these messages were
lost before.

Disabled feature value and feature group strategies are now left out of what is sent to the SDKs, as disabled
application and portfolio strategies already were. Editing a disabled strategy of any kind in the
Admin UI no longer turns it back on, and turning an application or portfolio strategy off or on now updates the
features that use it straight away. The features page no longer shows a feature group's strategy while it is turned
off.
