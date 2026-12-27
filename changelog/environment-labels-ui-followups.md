---
type: bugfix
---
When a save of an environment label is refused as a conflict and the labels can't be read again, the Admin UI no longer
guesses whether the name was taken or someone else changed the label. When an environment save is refused because a
label chosen for it was removed meanwhile, the environment dialog reads the labels again, stops offering the removed one
and says which it was.
