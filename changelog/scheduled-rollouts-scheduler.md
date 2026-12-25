---
type: feature
---
**Scheduled rollouts (API only for now).** A scheduled rollout changes a set of feature values in one environment at
times you choose: default values, the percentage and value of strategies (on the feature, or shared from the application
or portfolio), and values in feature groups. Each point is applied in the name of the person who enabled it, with their
permissions, and shows in the feature's history, webhooks and Slack messages. One can be paused, changed, resumed,
finished early or cancelled, and its owner is notified when it needs attention. It can be given to another owner while it
runs, and carries on in the name of whoever enabled it. The permissions the new owner lacks can be checked beforehand,
and they are told of them.
Once it is enabled, only people with the permissions to make its changes themselves can change what it does.
How often the server looks for changes to make is the system setting `scheduled-rollout.poll-seconds` (15 to 90 seconds,
unless the server's `mr.scheduled-rollout.min-poll-seconds` says otherwise).
