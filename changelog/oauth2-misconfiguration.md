---
type: improvement
---
FeatureHub now checks its OAuth2 settings when it starts. If `oauth2.providers` names a provider FeatureHub doesn't
have, a listed provider is missing a setting it needs, or `oauth2.redirectUrl`, `oauth2.adminUiUrlSuccess`,
`oauth2.adminUiUrlFailure` or a provider's URL isn't a full http or https URL, it logs each problem and doesn't start.
A server that used to start with an unknown name in `oauth2.providers` next to working ones will now stop until that
name is removed.

When an OAuth2 sign-in fails, the sign-in failure page now says why: FeatureHub's settings don't match the provider's
(such as a wrong client id, secret or callback URL), the provider couldn't be reached, the provider refused the sign-in
or didn't give an email address, or the sign-in expired. It only says "You are not authorised" when the person signed
in but may not use FeatureHub. The server log names the provider, the token endpoint, the provider's error and the
setting to check, without logging secrets or tokens. A Keycloak token without an email address no longer signs in
someone whose email address is "null".
