---
type: bugfix
---
A new installation that only has single sign-on (`auth.disable-login=true`) can be set up. The setup page did nothing
when it was submitted, and the first person to sign in wasn't made a superuser, so nobody could administer FeatureHub. An
installation that this left without a superuser has to be set up again with an empty database.

When FeatureHub is set up with an identity provider, the first person to sign in becomes the superuser. So limit who the
provider lets in, and sign in as soon as you have finished setup. See "Setting up FeatureHub with single sign-on" in the
identity documentation.
