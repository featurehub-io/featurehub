---
type: feature
---
The page that edits a feature value in the Admin UI now has two tabs, Values and History. Values lists who gets which
value in the order the strategies are checked: the feature's inline strategies, then application, portfolio and feature
group strategies, each in a block of its own with who they are for, and the default value last. Strategies are dragged
to change their order within their block, and existing application and portfolio strategies are found by searching when
you add one. An application or portfolio strategy added to a flag now starts with the opposite of the default value.
History says what each change was, in one environment or in all of them together, goes back to the first one, and has a
link of its own.
Saving a value now stays on its page, rather than going back to the features, so another environment can be changed
next. The features table shows the default value after the strategies too. Strategies of a locked value can no longer be
moved with a screen reader.
