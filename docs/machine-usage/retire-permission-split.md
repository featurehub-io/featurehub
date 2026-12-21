# Splitting the RETIRE permission out of CHANGE_VALUE

Status: plan for review, nothing is implemented. Findings below were read from the code on `main`.

## Why

Retiring a feature value in an environment makes the SDKs stop seeing it, so an application falls back to the code's
default. That is a different act from setting its value, and today it needs `CHANGE_VALUE`. We want a separate
environment permission, `RETIRE`, so a group or service account can be allowed to do one and not the other.

Both directions are wanted: someone who can set values but must not retire (retiring a production flag removes it
from every SDK), and someone who can retire stale flags but must not set values.

## How it works today

- The environment permission enum is `RoleType` (`READ`, `LOCK`, `UNLOCK`, `CHANGE_VALUE`, `EXTENDED_DATA`), defined
  in `backend/mr-api/end2end-common.yaml` and generated into Java, Dart and the test SDK client. There is a second,
  older enum in `backend/mr-db-api/src/main/java/io/featurehub/db/model/RoleType.java` (no `EXTENDED_DATA`). Only a
  commented-out import refers to it, so it looks dead; delete it or leave it, but it does not need the new value.
- Stored as comma separated strings: `fh_acl.roles` (group permissions per environment, `varchar(255)`) and
  `fh_service_account_env.permissions` (service account permissions, `varchar(200)`). Adding `,RETIRE` fits easily.
- `ConvertUtils.splitEnvironmentRoles` silently drops names it does not know. That makes an old server safe to read a
  new value, but see the rolling upgrade section for the write side.
- `PersonFeaturePermission.hasChangeValueRole()` is the single check used by the write paths. Retire is gated by it in
  `UpdateFeatureApi.updateSelectivelyRetired` (history aware update) and in `updateFeatureValue` (value with no
  history, the path the test SDK uses).
- `UpdateFeatureApi.onlyCreateFeatureValueForEnvironment` copies `retired` from the request onto a new value with no
  permission check at all. `FeatureSqlApi.createFeatureValueForEnvironment` only requires change value, lock or
  unlock to get that far. So today a lock-only person can create a value that is already retired. This is an
  existing gap and the split must close it (see Backend).
- Superusers and portfolio admins get `RoleType.values()` / `RoleType.entries` in `EnvironmentSqlApi.personRoles` and
  `ApplicationSqlApi`, so they pick up `RETIRE` automatically.
- Edge test SDK `PUT` (`FeatureUpdate.kt`) never sends `retired`, and `TestSDKFeatureUpdateService` keeps the stored
  value, so it cannot retire. No Edge behaviour change is needed.
- Dacha and Edge only use `EXTENDED_DATA` and the roles for the test SDK. They need the new enum value to
  deserialise, not new logic.
- Personal access tokens are scoped (`feature-values` covers "locking, setting values, retiring"), then still checked
  against the person's roles. The scope stays as it is; the role check is what changes.

## Decisions to confirm

1. Name: `RETIRE`. Alternatives are `RETIRE_FEATURE` or `RETIRED`; the other names are verbs, so `RETIRE`.
2. Does `RETIRE` imply `READ` like the others? Yes: `ConvertUtils` already adds `READ` when any role is present.
3. Does `CHANGE_VALUE` keep implying retire afterwards? Recommendation: no. After the migration they are
   independent, otherwise the split is meaningless. The migration is what protects existing users.
4. Does `LOCK`/`UNLOCK`/application `FEATURE_CREATE` imply `RETIRE`? No. Retire stays environment scoped, and
   `FEATURE_EDIT_AND_DELETE` (archive the whole feature) stays separate.
5. Locked values stay protected: retiring a locked value is still refused unless unlocked in the same update.
6. Until the migration job has run, groups and service accounts that only hold `CHANGE_VALUE` lack `RETIRE`. A server
   that finds the job locked by another starts serving without waiting (`ComplexUpdateMigrations.runJobs`), and a
   failed job is logged and left for the next start. Pick one rule:
   - (recommended) while the `split-retire-permission` row in `fh_after_mig_job` is not complete, retire also accepts
     `CHANGE_VALUE`; the check reads the row (cached once it is complete) and the fallback is removed in a later
     release; or
   - a server does not start serving until the job is complete, and a failed job stops it starting.
7. Old MR nodes: an old node saving a migrated group writes it back without `RETIRE`, and the job never runs again to
   restore it. Recommendation: stopping every old MR node before a new one starts is a required upgrade step, stated
   as a breaking change in the release notes, not a warning.
8. Older clients (scripts, other tooling, an Admin UI cached from before the upgrade) that save whole permission lists
   drop `RETIRE`. Stopping old servers does not prevent this. Choose between requiring compatible clients (release
   notes, breaking change) and a server-side safeguard, for example keeping a stored `RETIRE` when a save that holds
   `CHANGE_VALUE` omits it, until a later release. The safeguard means an admin cannot remove `RETIRE` through a client
   that does not know it, which is the point, but it also needs a way to remove it on purpose (the new Admin UI).

## Backend changes

1. `end2end-common.yaml`: add `RETIRE` to `RoleType`. Rebuild `mr-api`. Check `merge-yaml-plugin` lists need no change
   (only the component file changes; never edit `final.yaml`). Do not touch `infra/api-bucket/files/`.
2. `PersonFeaturePermission`: add `hasRetireRole()`. Do not fold it into `hasWriteRole()` blindly: a person with
   only `RETIRE` must be allowed to reach the update path, so `hasWriteRole()` and the `FeatureSqlApi` condition at
   line 101 must include it, while value changes remain gated on `hasChangeValueRole()`.
3. `UpdateFeatureApi`: switch the two retired checks to `hasRetireRole()`, and add the missing checks in the create
   path (`onlyCreateFeatureValueForEnvironment`): `retired=true` on creation needs `RETIRE`, and any
   `rolloutStrategies`, `rolloutStrategyInstances` or `portfolioStrategyInstances` on creation need `CHANGE_VALUE`,
   as they do on update. The strategy gap exists today for `LOCK`/`UNLOCK`-only people; widening `hasWriteRole()` to
   `RETIRE` would open it to retire-only people too, so it is closed in the same change. The checks are in
   `onlyCreateFeatureValueForEnvironment` itself, so every caller of it gets them.
4. Review the other `hasChangeValueRole()` call sites (lines 217, 426, 713, 899, 981, 1074). They are about value and
   strategies and should stay on `CHANGE_VALUE`, but each must be confirmed not to reject a request that only changes
   retired. The admin UI sends the whole value, so a retire-only person submitting an unchanged value must not be
   refused for "changing" it.
5. `TestSDKFeatureUpdateService`: no change, but add a test that the service account without `RETIRE` cannot retire
   through any path.
6. `FeatureGroupResource.allowedCreatePermissionsOnEnvironment` is about feature groups changing values, so it stays
   on `CHANGE_VALUE`.
7. Webhook and Slack messages already report `retiredUpdated`; no change.
8. Group and service account update paths (`GroupSqlApi.resetEnvironmentAcl`, `ServiceAccountSqlApi`
   `convertPermissionsToString`) already persist whatever the enum holds. Confirm the check that a person can only
   grant roles they hold treats `RETIRE` like the rest.

## Migration job

Use the existing after-migration mechanism (`fh_after_mig_job`, run by `ComplexUpdateMigrations` at MR start, once,
in one transaction, one server wins the lock). Ids used so far are 1 to 5, so this is id 6.

1. Add migration `1.43__retire_permission.sql` for every dialect directory under `dbmigration/` (h2, mariadb,
   mysql, oracle, postgres) plus `dbmigration/model/1.43__retire_permission.model.xml` with an empty change set, the
   same shape as `1.40__encrypt_stored_secrets`. The SQL is one line:
   `insert into fh_after_mig_job(id, completed, job_name) values (6, false, 'split-retire-permission');`
2. Register `"split-retire-permission"` in `ComplexUpdateMigrations.jobRunner`, calling a new method on an existing
   API (suggest `GroupApi` for ACLs and `ServiceAccountApi` for service accounts, one runnable calling both, so the
   two halves commit together).
3. Group permissions: for every `DbAcl` with an environment (not application ACLs, whose roles are a different
   enum) whose roles contain `CHANGE_VALUE` and not `RETIRE`, append `RETIRE`. Keep the list sorted the way
   `resetEnvironmentAcl` writes it. Query on the environment ACLs only, and do not change `READ`.
4. Service accounts: for every `DbServiceAccountEnvironment` whose permissions contain `CHANGE_VALUE` and not
   `RETIRE`, append `RETIRE`.
5. Idempotent and batched: skip rows that already have `RETIRE`, update in batches (the clean-up batches elsewhere use
   at most 1000), and match the role as a whole token, never by substring.
6. Cache and clients: service account permissions are published to Dacha and Edge, so the job must republish the
   service accounts it changed (the same publish `ServiceAccountSqlApi` does when permissions change). Group
   changes affect only MR. The job runs inside the `ComplexUpdateMigrations` transaction that marks it done, so it
   must not publish from inside its runnable: if the job then failed, Dacha and Edge would hold permissions that were
   rolled back. The runnable collects the changed service account ids, and they are published after that transaction
   commits (a post-commit callback on it, or `runJobs` running a job's follow-up after `tx.commit()`).
   Recovery: a failed publish is logged with the service account ids. Confirm during implementation that Dacha
   reloads a service account from MR when it restarts or misses it in its cache; if it does not, publishing has to be
   retried until it succeeds, or a start-up step has to republish every service account that holds `RETIRE` until a
   publish has succeeded.
7. Audit: write nothing to feature history. Log the counts (groups, service accounts) at info.
8. "All users with the existing permission": permissions belong to groups and service accounts, not people, so
   updating the groups gives every member of them the new permission. Superusers and portfolio admins need nothing.

## Rolling upgrade and compatibility

- An old MR node, while it still runs, ignores `RETIRE` on read and any group saved by it writes back only the roles
  it knows, silently removing `RETIRE` (see decision 7). The job runs only once, so it cannot repair a group an old
  node saved afterwards. The repair is to give `RETIRE` back by hand to the groups or service accounts affected. Do
  not advise re-running job 6: it adds `RETIRE` to every holder of `CHANGE_VALUE`, including those an admin has since
  removed it from on purpose.
- Old Dacha and Edge receiving `RETIRE` in a service account permission list depend on how Jackson handles unknown
  enum values in the generated Dacha and Edge clients. Verify this with a test against the previous release's
  generated model before shipping, and if it fails, order the upgrade as Dacha and Edge first.
- API clients that save whole permission lists (older admin UI builds, scripts, the e2e tests, any other tooling) and
  do not know `RETIRE` will drop it on a save (see decision 8).
- Other code built on these classes and APIs must be built against the branch and checked for anything that
  reconstructs permission lists or uses the role names.

## Admin frontend

1. Regenerate the Dart API client (`app_mr_layer`); the generated enum gains `RETIRE`, which makes the exhaustive
   `switch` in `utils.dart` `RoleTypeExtensions.humanReadable` fail to compile until a case is added.
2. Add a Retire column to the group permissions table (`group_permissions_widget.dart`) and the service account
   permissions table (`service_account_permissions_widget.dart`). The header today is "Change value / Retire"
   (`permChangeValue` in `app_en.arb`); rename it and add `permRetire` with a description. Update `app_zh.arb`.
3. Retire checkbox in `edit_feature_value_widget.dart`: enabled by `RoleType.RETIRE`, not `CHANGE_VALUE`. The value
   editor, strategies (`strategy_card.dart`) and feature groups keep using `CHANGE_VALUE`. The "can save" test at
   line 38 must also accept `RETIRE`, so a retire-only person can save.
4. Update the retired-status tooltip text.
5. Tests: Flutter widget tests for the two permission tables and the retire checkbox visibility.

## Tests

- Spock, `mr-db-features`: retire allowed with `RETIRE` only; refused with `CHANGE_VALUE` only; value change allowed
  with `CHANGE_VALUE` only; both paths (history and no history); locked value; creating a value with `retired=true`
  without `RETIRE` is refused (this fails before the change, which proves the gap); creating a value with strategies
  (each of the three kinds) as a `RETIRE`-only and as a `LOCK`-only person is refused.
- Spock, `mr-db-sql`: the migration job on a mix of groups and service accounts (has both, has only
  `CHANGE_VALUE`, already has `RETIRE`, no roles, application ACL, substring look-alikes), run twice for
  idempotence, and a failure part way leaving the job unmarked. Model it on `ComplexUpdateMigrationsSpec`.
- Spock, publishing: changed service accounts are republished, unchanged ones are not, and nothing is published when
  the job fails and its transaction rolls back.
- Spock: the rule chosen in decision 6 (retire during the window before the job completes).
- e2e-sdk cucumber (`adks/e2e-sdk`): the existing `@retired`/service account steps in `service_accounts.ts` and
  `group.ts` pass `CHANGE_VALUE`; add scenarios for a group with `RETIRE` only and `CHANGE_VALUE` only, and check the
  test SDK still cannot retire.
- Playwright (`adks/admin-ui-e2e`): update `group-permissions.spec.ts`, `people-permissions.spec.ts`,
  `server-permissions.spec.ts` and `lock-permissions.spec.ts` for the new column, add the test ids
  (`sa-permission-{environment}-RETIRE`) and update the README list.

## Documentation

- `docs/modules/ROOT/pages/service-accounts.adoc`, `features.adoc` (lines 44 and 63), `users.adoc`,
  `capabilities-explained.adoc`, `troubleshooting.adoc`, `feature-groups.adoc`: they say retire needs
  `CHANGE_VALUE`. Use ordinary example data in user facing docs.
- Release notes: what changed, that existing `CHANGE_VALUE` holders were given `RETIRE`, the upgrade steps from
  decisions 7 and 8, and how to give `RETIRE` back by hand if an old node or client removed it.

## Suggested order of work

1. API enum, `PersonFeaturePermission`, `UpdateFeatureApi` checks and the create gap, with Spock tests first.
2. Migration SQL for all dialects, job, publish, with tests.
3. Admin frontend and Flutter tests.
4. e2e-sdk and Playwright updates.
5. Docs and release notes.

## Open questions

- Is the old `io.featurehub.db.model.RoleType` really dead, as it appears?
- Should a person who may only retire be able to un-retire? This plan says yes (same permission both ways).
- Should the migration also run for deployments that never had `CHANGE_VALUE` groups? It is a no-op there.
