---
type: security
---
SAML sign-in now refuses a response that answers a login request FeatureHub didn't send (or already answered, or sent
for another provider, or more than `saml.request-ttl-minutes` ago), and refuses any assertion that has already been
used while it is valid, for up to a day (an assertion valid for longer is remembered for a day only, and a warning is
logged: keep your provider's assertion lifetime under a day). Unsolicited responses, such as signing in from the provider's app dashboard, are still accepted. The checks are
shared between Management Repository servers through database migration 1.48 (`fh_saml_request`,
`fh_saml_assertion`). A login started before the upgrade, or on a server not yet upgraded during a rolling deploy, is
refused once and works when tried again. The check stops replayed responses; it doesn't tie a response to the browser
that started the login.
