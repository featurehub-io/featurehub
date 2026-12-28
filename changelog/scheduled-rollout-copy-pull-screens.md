---
type: bugfix
---
Copying a scheduled rollout and pulling changes to a copy in the Admin UI:

- two strategies can't be matched to the same one when copying, and the page says which two are;
- copying one that has been changed meanwhile uses its name, description and unlocking as they are now;
- creating a copy leaves you where you are if you have moved to another application meanwhile;
- *Copy from another environment* is offered as soon as the application has another environment;
- a point that a match brings to the time of another says so, and the changes can't be pulled until one is moved;
- skipping changes that are out of date closes the question and shows the changes as they are now.
