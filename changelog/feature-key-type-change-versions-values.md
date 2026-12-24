---
type: feature
---
Changing a feature's key or type now gives each of its values a new version, recorded in the feature's history by
the person who made the change, so SDKs and integrations see that the feature changed. Feature update webhooks for
the change carry the previous and new key (`featureKeyUpdated`) or type (`featureValueTypeUpdated`), and Slack
messages say what changed. Each history entry now records the feature's key and type at that version (`key` and
`type` in the feature history API), and its value is shown using that type.
A value that can't be read as the type its entry recorded (text kept when a feature became a number) is shown as
it was stored, rather than failing the history. If someone saves one of the feature's values while the key or type
change is being made, the change is refused as changed elsewhere (422) and nothing is changed.
Asking for history by `featureKeys` also finds the versions recorded while a feature had that key, so a feature's
history before a rename can be found by its old key.
