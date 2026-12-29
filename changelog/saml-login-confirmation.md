---
type: security
---
SAML sign-in signs a response in straight away only in the browser that started the login: from FeatureHub's login
button, a typed or bookmarked `/saml/{provider}/auth` link, or a login that person already said yes to in that
browser (remembered for 30 days, for that person and provider). Any other response, such as one from the provider's
app dashboard the first time, or one pushed into the browser by someone else, first asks the person whether to sign
in, and as whom. This stops someone signing another person in to their own account (login CSRF). The login button
(and `/initialize`, with a single provider) now hands out FeatureHub's own `/saml/{provider}/auth`, so a login request
is only recorded when a browser actually starts one.
