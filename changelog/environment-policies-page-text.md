---
type: improvement
---
Environment policies are explained more clearly in the Admin UI:
- The text at the top of the Environment policies page says that policies are optional, and that the "No policy" settings
  apply by default when you create a new environment. The box for them is titled "No policy (default)".
- Wherever a policy's settings are listed (the Environment policies and Environments pages), "Feature defaults", which
  new features start with (for example, "Locked when created"), are separate from "Environment settings": whether AI
  agents can make changes. The delete warning and legacy production are no longer listed there; you still set them when
  you edit a policy.
- The policy editor has less text, with what new features start with under one "Feature defaults" heading.
- The checkbox for legacy production is now "Report as production in the Admin SDK (API)", and says who needs it: people
  whose Admin SDK (API) scripts or integrations, written for FeatureHub 1.11 or earlier, read an environment's
  `production` field.
- You can select and copy the text on both pages.
