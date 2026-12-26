---
type: bugfix
---
When a SAML identity provider answers a metadata request with an error, FeatureHub now closes that response, so a provider that keeps failing no longer holds connections open.
