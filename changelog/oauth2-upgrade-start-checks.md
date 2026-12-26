---
type: breaking
---
Check your OAuth2 and SAML settings before upgrading: FeatureHub now refuses to start, and logs which setting is wrong,
where an earlier version started anyway. This happens when `oauth2.providers` names a provider FeatureHub doesn't have
(even next to ones it does), when a Google, GitHub or Azure provider's `secret` is missing or blank, or when a URL
setting isn't a full `http://` or `https://` URL. `oauth2.adminUiUrlSuccess`, `oauth2.adminUiUrlFailure`,
`saml.adminUiUrlSuccess` and `saml.adminUiUrlFailure` may still be a path on the server, but it must start with a single
`/`: one starting with `//` is refused, as a browser takes it as the address of another host.

The generic OAuth2 provider's documentation now says how it sends the client secret when the provider's metadata
doesn't say which ways it takes, and the server log no longer blames a missing browser cookie for a sign-in callback
this server never started.
