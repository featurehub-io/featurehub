---
type: bugfix
---
Slack: it can be enabled in the same save as its token. An environment's Slack settings say they were updated only once they have been saved, and show the error if they weren't. The message delivery status loads each page once, retries the page that failed, and follows the chosen environment. The headers for an external delivery service no longer start with an empty `slack.encrypted` row.
