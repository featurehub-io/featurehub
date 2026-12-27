---
type: bugfix
---
The AI assistants' settings can't be changed while they are being saved, as a change made then could be lost, or refused
after part of the settings had been saved. When something typed can't be saved, the reason is also shown beside the Save
button. A length of time set through the API with a sign in it, such as `PT1H-30M`, is shown rather than left blank. AI
assistants are told to send the version they read with whichever tool makes a change, not only `set_feature_value`.
