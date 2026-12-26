---
type: improvement
---
FeatureHub now checks its OAuth2 settings when it starts, and logs each problem and doesn't start if:

- `oauth2.providers` names a provider FeatureHub doesn't have. A server that used to start with an unknown name next to
  working ones will now stop until that name is removed.
- a setting a listed provider needs is missing or blank. A `secret` that isn't set for the generic provider or Keycloak
  is only warned about, as a public client has none; those two now work without the setting, where before it had to be
  there, if only blank.
- `oauth2.redirectUrl` or a provider's URL isn't a full http or https URL.
- `oauth2.adminUiUrlSuccess` or `oauth2.adminUiUrlFailure` isn't a full http or https URL, or a path on the server
  starting with `/`.

When an OAuth2 sign-in fails, the sign-in failure page now says why: FeatureHub's settings don't match the provider's
(such as a wrong client id, secret or callback URL), the provider couldn't be reached, the provider refused the sign-in
or didn't give an email address, or the sign-in expired. It only says "You are not authorised" when the person signed
in but may not use FeatureHub. The server log names the provider, the token endpoint, the provider's error and the
setting to check, without logging secrets or tokens. A Keycloak token without an email address no longer signs in
someone whose email address is "null".
