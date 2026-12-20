# Changelog

Entries for each release are collected here from the files in `changelog/` by `tools/release-ready`. Do not edit
this file by hand for an unreleased change: add a file to `changelog/` (see `changelog/README.md`).

## 1.11.0

Also includes everything released in 1.10.1 and 1.10.2.

### Breaking changes

- Portfolio admins can only manage people within their own portfolios, and can no longer see or manage superusers. They
  only see the registration tokens of people they may manage, and only portfolio admins get environment webhook details
  decrypted.
- CORS: every response carries the same `Access-Control-Allow-Origin` and `Expose-Headers`, and no
  `Access-Control-Allow-Credentials` is sent.
- Edge API 1.1.10 requires the non-nullable fields of `FeatureState` and adds parameters through which SDKs identify
  themselves. The management API (1.3.x) reflects the API from 1.11.0 onwards.
- Strategy rules that can never match their value type are rejected when they are new or changed (and new IPv6 rules
  are rejected); existing rules are left alone.

### Security

- OAuth2 login checks its state and uses one `__Host-` state cookie per login; a trailing slash on the callback URL still
  works. The session cookie is `SameSite=Lax` and `Secure` on https.
- Logout always clears the session, and redirects and analytics are safer: no http from an https page, and refused
  redirects are reported (#829).
- SAML: the new service provider certificate, not the current one, is published during certificate rotation.
- Secrets left in plain text are now encrypted, every secret in an encrypt list is encrypted, and secrets sent back
  unchanged are kept (#801). Encryption never puts the secret, or its ciphertext, in exception messages.
- Authorisation fixes: updating an environment authorises the environment being changed (#797); a service account can
  only be updated or deleted by someone with admin rights on its portfolio (#796); only people with access to an
  application can read its strategies; deleted groups no longer give their members access; updating a feature only
  attaches its own portfolio's filters; the application summary no longer counts permissions of deleted environments,
  groups or service accounts.
- Registration tokens: renewing one for an unknown person renews nothing, and renewing reports the right person or not
  found.
- Password hashes: iteration settings are honoured, an odd hash never fails a login, and an old hash is upgraded from
  the form of the password that matched (#823).
- Dependency CVEs fixed: jackson, lz4-java (pinned to 1.11.4), handlebars; the Base64 intrinsics are turned off in the
  images (CVE-2026-114938).
- Request baggage no longer leaks to the next request on a thread, and telemetry keeps keys out of client span names.
- Clear the password reset flag on SSO login (#1334).

### Features

- Strategy improvements: a strategy details hover card for every strategy type on the dashboard, the strategy count for
  portfolio strategies, and a larger limit on strategies in the feature editor's list (#1316, #1331, #1333, #1341,
  #1353).
- Strategy matching follows rollout-strategies 2.0.0: lists, BOOLEAN and nulls, clock boundaries for every date rule,
  and emoji keys hashed with murmur3 as the spec says. An attribute with no type never matches, rather than throwing.
- Maintenance window support: MR announces it and the admin app shows a banner that reacts to header changes on every
  response and only enters maintenance on a 503. The maintenance responder has metrics and load balancer support
  (#1324, #1339, #1354).
- Deleted features can be shown and restored (#1326).
- Party-server can run without the embedded NATS: events can stay in-process or go to an external NATS, Pub/Sub or Kafka
  (#1364).
- Redis fallback for Dacha2 cache misses while MR is down (#1348), migrated to Jedis 8.
- Edge does not send features again when the correct `Last-Event-ID` is provided (#1328).
- Polling several API keys answers an unchanged poll with a 304 (#779).
- Fastly is purged when an environment or service account is updated or deleted (#1345).
- The Slack token can be cleared and reset (#1346).
- Feature editors can see service accounts that match a feature filter.
- The admin app builds and runs as WebAssembly.
- The read replica database can be configured with environment variables (#822).
- A memory advisor (`tools/jvm-memory-advisor`) and a docs page for sizing memory and heap from the top down; images
  default their heap in `JDK_JAVA_OPTIONS` (capped at 75%) so it can be overridden.
- Request handling runs on virtual threads (Grizzly 5 workers and Jersey managed async) (#1389).

### Improvements

- Dacha2 is more robust: cache events arriving out of order, during loads and after eviction are handled; late events
  no longer bring back what was deleted; a newer environment no longer replaces newer feature values; a newly created
  feature survives an environment list read before it; deleting, re-keying or changing the permissions of an evicted
  service account takes effect; updates to one service account or environment are applied one at a time; the features
  gauge is counted from the cache and reads zero once the cache is closed (#784, #809).
- Edge no longer blocks threads forever on lost Dacha requests, notices SSE clients leaving, and holds SSE updates
  safely (#781). edge-rest in SQL mode returns environment info, honours `excludeRetired` and parses roles as Dacha2
  does (#789).
- Liveness no longer depends on the database or messaging (#818).
- Pub/Sub: a message that can never be processed is not redelivered for ever, each message is acked or nacked once,
  and subscriptions can be made with no backoff configured (#805, #806). Kafka pauses properly after poll errors and is
  healthy again once polling works (#807). NATS only counts a lost connection as a disconnect (#810).
- A session's last seen time is written at most once a minute, not on every request.
- The pool for `@ManagedAsync` is bounded and the listener that was started is shut down (#819).
- Slack messages are built as real JSON in the organisation's message format.
- Test SDK updates check the key's environment and roles, retry real conflicts, and ignore updates the roles or the
  lock don't allow (#815).
- The Admin UI shows when requests to the server are outstanding, has readable text, named icon buttons and more test
  ids, and a proof of concept of browser tests (`adks/admin-ui-e2e`) that an AI agent can drive.
- Telemetry names spans after hosts a URI can't parse and decodes baggage values; error and warning logs are counted in
  the google log format too (#825).
- The strategy editor stops offering conditions that never match their value
  type; shared strategies are placed by their neighbours, never attached once archived, and a stale save no longer
  drops or reorders them (#821).

### Bug fixes

- SSO-only first boot no longer bricks the install (#811).
- Two logins at the same time no longer fail with a 500.
- Duplicate `fh_userstate` rows no longer break hidden environments (#1225).
- Feature history asking only for hidden environments gives nothing (#798).
- A request body that isn't valid JSON, or doesn't fit its type, is a 400, and a malformed Edge test SDK update is a 400
  rather than a 500 (#788).
- Retiring a locked value with no history is refused, and the test SDK never creates a missing boolean value.
- Admin UI: saving shown environments is queued one at a time with their application; switching portfolio no longer
  fails or keeps the last one's data (#831); application settings no longer jump to the Integrations tab; setup
  progress refreshes after service account permissions change; group member managers can add people to groups and
  manage their members; Delete on strategies is only offered to people who may delete them; the action log shows the
  right user (#1330); fixed overflow in the feature filters table (#1327); an info card tooltip's light mode contrast
  (#1335); the GA4 web eval call (#1336); group editing shows superusers cannot be removed from the portfolio admin
  group (#1301).
- Environment access skips deleted groups.
- Strategy details and auditing fixes (#1349, #1360); stale saves after an archive are no longer a deletion; webhooks
  report a feature value's own percentage before and after.
- Redis full sync checks it still holds its lock before the sweep.
- Memory leaks found and fixed in a systematic heap examination (#1313, #1317, #1320), and the old UpdateGroup API is
  reinstated (#1319).
- Matchers: a long client version can't overflow the stack.
- Edge update blocks require a `blocked` key in the block file (#1358).

### Documentation

- Memory and heap sizing, maintenance window and maintenance properties, what Portfolio Admins can manage for users and
  Admin Service Accounts (and which releases it is in), and DockerHub READMEs (#1344).
