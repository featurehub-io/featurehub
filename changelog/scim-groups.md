---
type: feature
---
SCIM can now push your identity provider's groups to FeatureHub. A superuser maps each one to FeatureHub groups, and
its members are in those groups for as long as they are in it. People an admin adds to a group stay in it whatever the
identity provider does. Mapping to the superuser group, a portfolio's administrator group or a group that manages a
portfolio's members is off unless the `scim.mapping.allow-superuser` or `scim.mapping.allow-portfolio-admin` System
Config setting allows it. See "User Provisioning with SCIM" in the documentation.
