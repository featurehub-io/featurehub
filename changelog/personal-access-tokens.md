---
type: feature
---
Personal access tokens: a person can create tokens to call the API with, limited by scope (including task scopes), by IP address and by expiry. An organisation setting limits which scopes tokens may hold, and an operator can switch tokens off or block them, with a change applying straight away. Tokens are rate limited before they are looked up, are revoked when an administrator resets the person's password, are not created while an admin's password reset is pending, and are deleted 90 days after they expire or are revoked. Requests whose token cannot be checked get a 503.
