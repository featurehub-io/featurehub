---
type: feature
---
Superusers can set up SCIM user provisioning in the Admin UI, on the new User provisioning page: turn SCIM on, set a
seat cap, create and revoke the tokens your identity provider uses, and map the groups it pushes to FeatureHub groups.
The SCIM API now refuses a request body holding more than one JSON value, and leaves each member's display name out
of a group when `members.display` is excluded.
