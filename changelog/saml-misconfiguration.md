---
type: improvement
---
FeatureHub now checks each SAML provider in `saml.idp-providers` when it starts. If a setting it needs is missing or
blank, a URL setting (`sp.base-url`, `saml.adminUiUrlSuccess`, `saml.adminUiUrlFailure`) isn't a full http or https
URL, the certificate or private key can't be read, or the provider's metadata can't be read, isn't at its URL or has no
single sign-on URL, it logs the setting that is wrong, for every provider, and doesn't start. A provider that is down
when FeatureHub starts doesn't stop it: FeatureHub fetches its metadata again every 30 seconds. Certificates and keys may now
keep their line breaks. A `sp.base-url` ending in `/` no longer gives URLs with `//saml/`: if your identity provider
was set up with such an ACS URL, change it to the one without the doubled slash.

When a SAML sign-in fails, the sign-in failure page now says why, as it does for OAuth2: the provider refused the
person (often because they aren't assigned to the application), FeatureHub's settings don't match the provider's (a
wrong ACS URL, audience, signature or metadata), the response expired, or the provider didn't send an email address or
name. The server log says what was wrong with the response and which setting to check, and names the attributes a
response without a name has rather than their values. A response for a provider FeatureHub doesn't have, or with no
`SAMLResponse`, now goes to the failure page instead of a 401 error.
