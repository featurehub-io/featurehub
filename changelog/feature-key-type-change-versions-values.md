---
type: feature
---
Changing a feature's key or type now gives each of its values a new version, recorded in the feature's history by
the person who made the change, so SDKs and integrations see that the feature changed. Feature update webhooks for
the change carry the previous and new key (`featureKeyUpdated`) or type (`featureValueTypeUpdated`), and Slack
messages say what changed. Each history entry now records the feature's key and type at that version (`key` and
`type` in the feature history API), and its value is shown using that type.
