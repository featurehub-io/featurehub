---
type: bugfix
---
A new installation that only has single sign-on (`auth.disable-login=true`) can be set up. The setup page did nothing
when it was submitted, and the first person to sign in wasn't made a superuser, so nobody could administer FeatureHub. An
installation that this left without a superuser has to be set up again with an empty database.
