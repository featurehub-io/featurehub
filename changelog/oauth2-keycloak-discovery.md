---
type: improvement
---
The Keycloak OAuth2 provider now finds its realm's endpoints in the metadata Keycloak publishes, so it works with
Keycloak 17 and later (whose URLs no longer start with `/auth`) as well as earlier versions, with the same
`oauth2.providers.keycloak.url` and `realm` settings. If the metadata isn't there, can't be used or can't be fetched (a
proxy may not let it through), FeatureHub logs a warning and signs people in at the URLs it used before. You can set
`oauth2.providers.keycloak.issuer` (or `metadata-url`) instead of `url` and `realm`: then a realm that isn't there stops
FeatureHub starting, saying where it looked.
