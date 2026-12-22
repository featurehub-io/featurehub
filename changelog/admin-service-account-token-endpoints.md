---
type: breaking
---
Portfolio Admins can no longer create an Admin Service Account that isn't in one of their groups (`400`), or reset
the token of one that is in no group (`403`). Its token would get whatever groups the account is put in later, so
only a Super Admin can do these. See "Portfolio Admins and Admin Service Accounts in no group" under 1.12.0 on the
Breaking Changes page of the documentation.

Admin Service Accounts can also have several personal access tokens, each with its own name, scopes and expiry.
Admins create, list and revoke them through the Management API (`/mr-api/person/{id}/access-tokens`). A Super Admin
can do this for any Admin Service Account, and a Portfolio Admin for one they can manage. A listed token says whether
it is a `legacy` one, moved from before Admin Service Account tokens were personal access tokens. Creating an Admin
Service Account, or resetting its token, now also says when the token expires (`whenTokenExpires`).
