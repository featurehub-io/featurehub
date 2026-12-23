---
type: breaking
---
Admin Service Account tokens are now personal access tokens. Existing tokens keep working: the first time the
Management Repository starts on this version, it moves each account's token into a personal access token, so nothing
needs to change in your automation. Please read the following before upgrading:

- **Tokens now expire.** A moved token expires one year after the upgrade. A token from creating an account, or from
  resetting its token, also lasts a year. Reset the token (or, once available, create a new one) before it expires.
- **A short outage during the upgrade.** While a rolling upgrade is in progress, servers still on the old version
  reject Admin Service Account tokens, and on the first start they are rejected until the move has finished (usually
  seconds). Expect a few minutes in which automation using these tokens gets `401` responses: upgrade when it isn't
  running, or let it retry. This happens whichever version you upgrade from, including when you skip versions. An
  account created, or whose token was reset, on an old server during the upgrade gets its token moved the next time
  the Management Repository starts: restart one server, or reset that token again, once the upgrade has finished.
- **Downgrading needs a reset.** A version from before this change can't find the moved tokens. If you roll back,
  reset each Admin Service Account's token. When you upgrade again, the tokens those resets gave are moved and the
  ones they replaced are revoked.
- **Token rules apply.** The tokens are refused while personal access tokens are turned off for the organisation,
  while the organisation doesn't allow the `full` scope, and while the account is in no group (`403`). Creating an
  account or resetting its token is refused (`403`) when personal access tokens are turned off or `full` isn't allowed.
- **Some calls need an interactive login.** A token can't create people or Admin Service Accounts, reset an Admin
  Service Account's token, reset a password, or create or revoke tokens (`403`). Automation that does these with an
  Admin Service Account token must be done by a person signed in to the Admin Console instead.

See "1.12.0" on the Breaking Changes page of the documentation for the details.
