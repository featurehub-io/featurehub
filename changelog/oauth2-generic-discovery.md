---
type: feature
---
The generic OAuth2 provider can now find its endpoints in the provider's published metadata (OAuth 2.0 Authorization
Server Metadata, RFC 8414, or OpenID Connect Discovery): set `oauth2.providers.generic.issuer` (or
`oauth2.providers.generic.metadata-url`) instead of `auth-url` and `token-url`. FeatureHub checks the metadata is for
that issuer and supports the authorization code flow, decides from it how to send the client secret, and asks for the
`openid` scope by default. It fetches the metadata when it starts: wrong metadata stops it starting, and a provider
that can't be reached is tried again when someone signs in. The issuer, the metadata URL and the endpoints in the
metadata must be `https`, except on the same machine, unless you set
`oauth2.providers.generic.allow-insecure-metadata=true`.
