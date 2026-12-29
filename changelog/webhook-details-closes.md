---
type: bugfix
---
After closing a webhook's details on the Integrations page, the webhook's settings can be typed in again without
reloading the page. What was typed was lost, so replacing an encrypted header could save the word `value` as its secret.
