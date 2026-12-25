---
type: improvement
---
The Keycloak OAuth2 provider now finds its realm's endpoints in the metadata Keycloak publishes, so it works with
Keycloak 17 and later (whose URLs no longer start with `/auth`) as well as earlier versions, with the same
`oauth2.providers.keycloak.url` and `realm` settings. You can set `oauth2.providers.keycloak.issuer` instead of
them. A realm that isn't there now stops FeatureHub starting, saying where it looked, rather than failing when someone
signs in.
