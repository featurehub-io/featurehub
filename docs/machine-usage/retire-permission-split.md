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
- Three callers create values through `UpdateFeatureApi.onlyCreateFeatureValueForEnvironment`: updating one value
  (`FeatureSqlApi.createFeatureValueForEnvironment`, which updating a feature across environments also uses), updating
  all of an environment's features (`FeatureSqlApi.updateAllFeatureValuesForEnvironment`), and the test SDK. On `main`
  the second has no role check before a create, and none of them checks `retired` or strategies on a create. #1491
  fixes both as a bug, ahead of this change: `retired` and strategies on a create then need `CHANGE_VALUE`.
- `retired` defaults to `false` in the API, so a client that leaves it out when it updates a retired value is asking to
  un-retire it.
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
6. **Decided.** Until the migration job has run, groups and service accounts that only hold `CHANGE_VALUE` lack
   `RETIRE`. A server that finds the job locked by another starts serving without waiting
   (`ComplexUpdateMigrations.runJobs`), and a failed job is logged and left for the next start. So while the
   `split-retire-permission` row in `fh_after_mig_job` is not complete, retire also accepts `CHANGE_VALUE`. The check
   reads the row, and caches it once it is complete. It is applied where a person's roles are worked out, by adding
   `RETIRE` to the roles of someone with `CHANGE_VALUE`, so the check on an update and the roles the Admin UI is sent
   are the same, and its Retire checkbox works during this window too. This is temporary: see "Planned follow-up".
   A group saved with `CHANGE_VALUE` and not `RETIRE` in this window is still given `RETIRE` by the job.
7. Old MR nodes: an old node saving a migrated group writes it back without `RETIRE`, and the job never runs again to
   restore it. Recommendation: stopping every old MR node before a new one starts is a required upgrade step, stated
   as a breaking change in the release notes, not a warning.
8. **Decided.** Older clients (scripts, other tooling, an Admin UI page still open from before the upgrade) save whole
   permission lists without `RETIRE`, and stopping old servers does not prevent this. A client that knows `RETIRE` says
   so, and the server treats any other save as an older client's: see "Saves from older clients".
9. A client that leaves `retired` out un-retires a retired value today, if it holds `CHANGE_VALUE`. After the split,
   someone with `CHANGE_VALUE` and not `RETIRE` would have that whole update refused. Recommendation: make `retired`
   nullable with no default, and read a missing one as "leave it as it is".

## Saves from older clients

A new optional query parameter, `retireAware` (boolean), is added to every operation that saves environment
permissions:
- `PUT /mr-api/portfolio/{id}/v2/group` (`updateGroupOnPortfolioV2`)
- `PUT /mr-api/portfolio/{id}/group` (`updateGroupOnPortfolio`, deprecated)
- `PUT /mr-api/portfolio/{id}/service-account` (`updateServiceAccountOnPortfolio`)
- `POST /mr-api/portfolio/{id}/service-account` (`createServiceAccountInPortfolio`)
- `PUT /mr-api/service-account/{id}` (`updateServiceAccount`)

It is a query parameter, like `updateEnvironmentGroupRoles`, and not a field, so a client that reads an object and sends
it back can't send it by accident.

With `retireAware=true`, or when the list for an environment holds `RETIRE`, that list is saved exactly as sent.
Otherwise the list for each environment is compared with what is stored for it:
- it newly grants `CHANGE_VALUE` (including where nothing was stored): `RETIRE` is added, as that is what it used to mean;
- it leaves `CHANGE_VALUE` as it was, held or not: `RETIRE` stays as stored;
- it removes `CHANGE_VALUE`: `RETIRE` is removed too;
- it is empty: all the permissions are removed, as now.

Always adding `RETIRE` to `CHANGE_VALUE` would be simpler, but an older client could then give it back to a group an admin
had deliberately removed it from.

Creating a group takes no environment roles, and the environment operations return these lists without saving them, so
neither needs the parameter. The rule stays until the next breaking version of the API: removing it sooner would bring the
problem back.

## Backend changes

1. `end2end-common.yaml`: add `RETIRE` to `RoleType`. Rebuild `mr-api`. Check `merge-yaml-plugin` lists need no change
   (only the component file changes; never edit `final.yaml`). Do not touch `infra/api-bucket/files/`.
2. `PersonFeaturePermission`: add `hasRetireRole()`. Do not fold it into `hasWriteRole()` blindly: a person with
   only `RETIRE` must be allowed to reach the update path, so it must be included in:
   - `hasWriteRole()`, which gates both creating and updating, for one value and for all of an environment's values;
   - the create-only conditions: `FeatureSqlApi.createFeatureValueForEnvironment` (line 101) and, from #1491, the one
     at the top of `onlyCreateFeatureValueForEnvironment`.

   Value changes remain gated on `hasChangeValueRole()`.
3. `UpdateFeatureApi`, once #1491 is merged: move `retired` from `CHANGE_VALUE` to `hasRetireRole()` in
   `updateSelectivelyRetired`, in `updateFeatureValue` (whose check then covers the value and strategies as well as
   `retired`, so it has to be split in two), and in `onlyCreateFeatureValueForEnvironment`. Strategies of all three
   kinds stay on `CHANGE_VALUE`, so widening `hasWriteRole()` does not open them to retire-only people.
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
   `convertPermissionsToString`) already persist whatever the enum holds. Nothing checks role by role that a person
   only grants roles they hold: both are gated on being an admin (`GroupResource.updatePermissionCheck` needs a
   portfolio admin or superuser, `ServiceAccountResource` a portfolio or organisation admin), and admins hold every
   role. So `RETIRE` needs no new check here, only a test that someone who is not an admin can't grant it.
9. Add `retireAware` to the operations in "Saves from older clients", and apply its rule in one place used by
   `GroupSqlApi.updateEnvironmentMembersOfGroup` and by `ServiceAccountSqlApi` for both create and update.

10. While the job isn't complete, add `RETIRE` to roles that hold `CHANGE_VALUE` (decision 6) in one helper, used
    everywhere a person's own roles are worked out: `EnvironmentSqlApi.personRoles`, the roles by environment in
    `FeatureSqlApi` (which become `EnvironmentFeatureValues.roles`, what the Admin UI's feature editor reads), and the environment
    permissions in `ApplicationSqlApi`. Not in what a group or service account is shown to hold (`ConvertUtils`): the
    permission tables save that back, so it has to be what is stored.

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
   Recovery: the publish is best effort. A failed one is logged with the service account ids and not retried, because
   a Dacha or Edge entry without `RETIRE` changes nothing: Edge (`FeatureUpdate.kt`) only looks at `READ`, `LOCK`,
   `UNLOCK` and `CHANGE_VALUE`, the job only adds `RETIRE` where `CHANGE_VALUE` already is, and
   `TestSDKFeatureUpdateService` reads the permissions from MR's database, not from the cache.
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
  do not know `RETIRE` leave it out when they save, which the server allows for (see decision 8). Responses do hold
  `RETIRE`, so a strict client that rejects a value it doesn't know has to be updated: say so in the release notes.
  An Admin UI from before the upgrade does load: its generated `RoleType.listFromJson` skips names it doesn't know
  instead of throwing. Cover that with a Flutter test (a role list holding an unknown name), so it stays true for the
  next role added.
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
   line 38 must also accept `RETIRE`, so a retire-only person can save. The UI needs no knowledge of the migration: the
   roles the server sends already hold `RETIRE` while decision 6 applies.
4. Update the retired-status tooltip text.
5. Send `retireAware=true` from every save of permissions: the group's (`updateGroupWithEnvironmentRoles`), and the
   service account's create, edit and permissions saves.
6. Tests: Flutter widget tests for the two permission tables and the retire checkbox visibility.

## Tests

- Spock, `mr-db-features`: retire allowed with `RETIRE` only; refused with `CHANGE_VALUE` only; value change allowed
  with `CHANGE_VALUE` only; both paths (history and no history); locked value; creating a value with `retired=true`
  without `RETIRE` is refused; creating a value with strategies (each of the three kinds) as a `RETIRE`-only person is
  refused.
- Spock, `mr-db-sql`: the same through `updateAllFeatureValuesForEnvironment`, by adding `RETIRE`-only and
  `CHANGE_VALUE`-only rows to `BulkFeatureUpdateRolesSpec` (from #1491), and through
  `updateAllFeatureValuesByApplicationForKey` with different roles in each environment. Also an update that leaves
  `retired` out (decision 9).
- Spock, `mr-db-sql`: the migration job on a mix of groups and service accounts (has both, has only
  `CHANGE_VALUE`, already has `RETIRE`, no roles, application ACL, substring look-alikes), run twice for
  idempotence, and a failure part way leaving the job unmarked. Model it on `ComplexUpdateMigrationsSpec`.
- Spock, publishing: changed service accounts are republished, unchanged ones are not, and nothing is published when
  the job fails and its transaction rolls back.
- Spock: before the job completes, retire is allowed with `CHANGE_VALUE` only, and the roles sent for the person hold
  `RETIRE` while their group's still don't; once it has completed, retire is refused and the roles don't hold it.
- Spock, for groups and service accounts: each case in "Saves from older clients" without `retireAware`; with it, removing
  `RETIRE` and keeping `CHANGE_VALUE` is saved as sent; and `RETIRE` in the list is saved as sent without it.
- e2e-sdk cucumber (`adks/e2e-sdk`): the existing `@retired`/service account steps in `service_accounts.ts` and
  `group.ts` pass `CHANGE_VALUE`; add scenarios for a group with `RETIRE` only and `CHANGE_VALUE` only, and check the
  test SDK still cannot retire.
- Playwright (`adks/admin-ui-e2e`): update `group-permissions.spec.ts`, `people-permissions.spec.ts`,
  `server-permissions.spec.ts` and `lock-permissions.spec.ts` for the new column. Add `'RETIRE'` to the two role
  unions in `tests/support/mr.ts` (the environments given to `setGroupRoles`, and the service account permissions), and
  to the `sa-permission-{environment name}-{...}` ids in `README.adoc`.

## Documentation

- In `docs/modules/ROOT/pages`, these say retiring needs `CHANGE_VALUE`: `service-accounts.adoc` (line 29),
  `features.adoc` (line 44) and `users.adoc` (line 80). Change them, and add `RETIRE` to the permission lists in the
  first and last. The other pages that mention `CHANGE_VALUE` (`capabilities-explained`, `troubleshooting`,
  `feature-groups`) are about values and stay as they are. Use ordinary example data in user facing docs.
- Release notes: what changed, that existing `CHANGE_VALUE` holders were given `RETIRE`, the upgrade steps from
  decision 7, how to give `RETIRE` back by hand if an old node removed it, that strict clients may need updating to read
  the new value, and that a script has to send `retireAware=true` to remove `RETIRE` and keep `CHANGE_VALUE`.

## Suggested order of work

0. Merge #1491 (roles for creating values, and for updating all of an environment's features).
1. API enum, `PersonFeaturePermission` and `UpdateFeatureApi` checks, with Spock tests first.
2. Migration SQL for all dialects, job, publish, with tests.
3. Admin frontend and Flutter tests.
4. e2e-sdk and Playwright updates.
5. Docs and release notes.

## Planned follow-up

In a later release, remove the check from decision 6 that lets `CHANGE_VALUE` retire while the job isn't complete, with
its tests. Raise an issue for it when this ships. Before removing it, make sure the job has completed: an installation
that skips releases can upgrade straight to the one without the check, so that release should not start serving until the
job is complete.

## Open questions

- Is the old `io.featurehub.db.model.RoleType` really dead, as it appears?
- Should a person who may only retire be able to un-retire? This plan says yes (same permission both ways).
- Should the migration also run for deployments that never had `CHANGE_VALUE` groups? It is a no-op there.
