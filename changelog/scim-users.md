---
type: feature
---
Your identity provider (such as Microsoft Entra ID or Okta) can now create, update, deactivate and remove the people
who may sign in to FeatureHub, using SCIM 2.0. A superuser turns it on with the `scim.enabled` System Config setting,
and creates a SCIM token for the identity provider. An optional `scim.seat-cap` setting limits how many active people
SCIM may add. See "User Provisioning with SCIM" in the documentation.
