# Splitting CHANGE_VALUE into setting a value and retiring it

Status: plan for review, nothing is implemented. Findings below were read from the code on `main`.

## Why

Retiring a feature value in an environment makes the SDKs stop seeing it, so an application falls back to the code's
default. That is a different act from setting its value, and today it needs `CHANGE_VALUE`. We want separate
environment permissions, so a group or service account can be allowed to do one and not the other.

Both directions are wanted: someone who can set values but must not retire (retiring a production flag removes it
from every SDK), and someone who can retire stale flags but must not set values.

## How it works today

- The environment permission enum is `RoleType` (`READ`, `LOCK`, `UNLOCK`, `CHANGE_VALUE`, `EXTENDED_DATA`), defined
  in `backend/mr-api/end2end-common.yaml` and generated into Java, Dart and the test SDK client. There is a second,
  older enum in `backend/mr-db-api/src/main/java/io/featurehub/db/model/RoleType.java` (no `EXTENDED_DATA`). Only a
  commented-out import refers to it, so it looks dead; delete it or leave it, but it does not need the new value.
- Stored as comma separated strings: `fh_acl.roles` (group permissions per environment, `varchar(255)`) and
  `fh_service_account_env.permissions` (service account permissions, `varchar(200)`). Adding either new name fits easily.
- `ConvertUtils.splitEnvironmentRoles` silently drops names it does not know, so an old server can read a new value.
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
  `ApplicationSqlApi`, so they pick up new roles automatically.
- Edge test SDK `PUT` (`FeatureUpdate.kt`) never sends `retired`, and `TestSDKFeatureUpdateService` keeps the stored
  value, so it cannot retire.
- Dacha and Edge only use `EXTENDED_DATA` and the roles for the test SDK. They need the new enum values to
  deserialise, and Edge's check of `CHANGE_VALUE` for the test SDK has to accept `SET_VALUE` as well.
- Personal access tokens are scoped (`feature-values` covers "locking, setting values, retiring"), then still checked
  against the person's roles. The scope stays as it is; the role check is what changes.

## The roles

`CHANGE_VALUE` stays, and keeps meaning both. Two new roles each allow one half:

- `CHANGE_VALUE` (as today): set values and strategies, and retire;
- `SET_VALUE` (new): set values and strategies, not retire;
- `RETIRE` (new): retire and un-retire, not set values or strategies.

This is how the application role `FEATURE_EDIT` was split into `FEATURE_CREATE` and `FEATURE_EDIT_AND_DELETE`. Nothing
that is stored changes meaning, so **there is no data migration**: everyone who can retire today still can, before,
during and after the upgrade. An older version of this plan took retiring out of `CHANGE_VALUE`. That needed a migration
of every group and service account, a temporary rule while it ran, every old server stopped first, and a way to tell
which clients knew about the new role.

The Admin UI shows two columns, one for setting values and one for retiring. With both ticked it saves `CHANGE_VALUE`
alone, with one ticked it saves that role alone, and it never saves `CHANGE_VALUE` with either of the others. The API
accepts any combination, and a person can do whatever any of their roles allows.

## Decisions

1. **Decided.** Keep `CHANGE_VALUE` as both, with a separate role for each half, and no migration.
2. Names: `SET_VALUE` and `RETIRE`. `CHANGE` was considered, and is too easily confused with `CHANGE_VALUE`.
3. Both new roles imply `READ` like the others: `ConvertUtils` already adds `READ` when any role is present.
4. `LOCK`, `UNLOCK` and the application's `FEATURE_CREATE` don't allow retiring. `FEATURE_EDIT_AND_DELETE` (archive the
   whole feature) stays separate.
5. Locked values stay protected: retiring a locked value is still refused unless it is unlocked in the same update.
   That is about a value that exists. When one is created there is no lock to respect yet, and the existing rules on what
   lock it may start with apply to `RETIRE` as they do to `CHANGE_VALUE`: a boolean has to start locked unless the
   person can unlock, and any other type has to start unlocked unless they can lock. So someone with `RETIRE` alone can
   create a boolean that is off, locked and retired, and is refused one that is unlocked.
6. **Decided.** An update that leaves `retired` out keeps the current setting. Today it un-retires the value, and someone
   with `SET_VALUE` alone would have that whole update refused. So `retired` becomes nullable with no default in the API,
   and a missing one is read as "leave it as it is". Creating a value without it still creates one that isn't retired.
   Clients generated from the API as it is now fill in `false` themselves, so for them nothing changes until they are
   generated again.
7. The forced reload of old Admin UI pages (see "Compatibility") is a separate change that is released first.

## Backend changes

1. `end2end-common.yaml`: add `SET_VALUE` and `RETIRE` to `RoleType`. Rebuild `mr-api`. Check `merge-yaml-plugin` lists
   need no change (only the component file changes; never edit `final.yaml`). Do not touch `infra/api-bucket/files/`.
2. `PersonFeaturePermission`:
   - `hasChangeValueRole()` becomes `CHANGE_VALUE` or `SET_VALUE`, so every check of values and strategies that uses it
     accepts the new role;
   - add `hasRetireRole()`, which is `CHANGE_VALUE` or `RETIRE`;
   - `hasWriteRole()` accepts both new roles. It gates creating and updating, for one value and for all of an
     environment's values.

   The create-only conditions must accept `hasRetireRole()` too: `FeatureSqlApi.createFeatureValueForEnvironment` and,
   from #1491, the one at the top of `onlyCreateFeatureValueForEnvironment`.
3. `UpdateFeatureApi`, once #1491 is merged: `retired` moves to `hasRetireRole()` in `updateSelectivelyRetired`, in
   `updateFeatureValue` (whose check then covers the value and strategies as well as `retired`, so it has to be split in
   two), and in `onlyCreateFeatureValueForEnvironment`. Strategies of all three kinds stay on `hasChangeValueRole()`.
4. Review the other `hasChangeValueRole()` call sites in `UpdateFeatureApi`. Each must be confirmed not to reject a
   request that only changes retired: the Admin UI sends the whole value, so someone with `RETIRE` alone who sends an
   unchanged value must not be refused for "changing" it.
5. Three places look for `RoleType.CHANGE_VALUE` directly, and must accept `SET_VALUE`: `FeatureUpdate.kt` in Edge and
   `TestSDKFeatureUpdateService` (setting a value from the test SDK), and
   `FeatureGroupResource.allowedCreatePermissionsOnEnvironment` (feature groups set values). `RETIRE` gives none of them.
6. `ConvertUtils.toServiceAccountPermission` gives a person the SDK URLs (API keys) of a service account only if they hold
   every role it has, comparing names. Someone with `CHANGE_VALUE` must count as holding `SET_VALUE` and `RETIRE`, or
   they stop seeing the keys of an account that can do less than they can. Someone with both new roles must count as
   holding `CHANGE_VALUE`. Compare what the roles allow, in one helper.
7. Webhook and Slack messages already report `retiredUpdated`; no change to them, only to when it is set (item 9).
8. Group and service account update paths (`GroupSqlApi.resetEnvironmentAcl`, `ServiceAccountSqlApi`
   `convertPermissionsToString`) already persist whatever the enum holds. Nothing checks role by role that a person
   only grants roles they hold: both are gated on being an admin (`GroupResource.updatePermissionCheck` needs a
   portfolio admin or superuser, `ServiceAccountResource` a portfolio or organisation admin), and admins hold every
   role. So this needs no new check, only a test that someone who is not an admin can't grant the new roles.
9. An update without `retired` (decision 6):
   - `mr-api.yaml`: `FeatureValue.retired` becomes `nullable: true`, without its default. Its description says that
     leaving it out of an update keeps the setting, and that responses always have it. Older clients rely on that.
   - `ConvertUtils.toFeatureValue` sets it for a stored value. For a feature with no value yet it only has it from that
     default, so it has to set `false` itself.
   - `UpdateFeatureApi.updateSelectivelyRetired`: a missing one is no change, before anything is compared.
   - `UpdateFeatureApi.updateFeatureValue`: a missing one is the stored setting. `safeConvert` would make it `false`.
   - `onlyCreateFeatureValueForEnvironment` already reads a missing one as `false`.
   - `publishFirstRecord` builds the message for a create and for an update without history, from `featureValue.retired`
     as it is, and always gives `false` as the previous setting. It has to compare the saved setting with the one before:
     `false` for a create, and for an update the stored one, noted before `updateFeatureValue` changes it. Using the saved
     setting alone would report `retiredUpdated` for every such update of a value that was already retired.

## Compatibility

- **Existing groups, service accounts and scripts** use `CHANGE_VALUE`, which old and new servers and clients all
  understand in the same way. Servers can be upgraded one at a time.
- **An old Admin UI page, server or script that saves a whole permission list** leaves out names it doesn't know. A
  group or service account holding only `SET_VALUE` or `RETIRE` loses it. That takes access away and never gives any, and
  only happens once someone has started using the new roles; an admin can grant it again. Release notes: don't use the
  new roles until every server has been upgraded.
- **Old Admin UI pages** are made to reload, by raising the Admin UI level in this change (see `admin-ui-reload.md`,
  added by #1494).
  That can't reach pages loaded from a version before the forced reload existed, so it is released first, ideally a
  release earlier. Skipping that release is still safe, with the limit above.
- **An old page used by someone who only has a new role** shows them the feature as read only until it is reloaded.
- **Old Dacha and Edge** receive the new names in a service account's permissions. Whether they skip or reject an unknown
  enum value depends on the generated model: verify it with a test against the previous release's before shipping, and
  if it is rejected, the upgrade order is Dacha and Edge first. An old Edge refuses to set a value for a service account
  that only has `SET_VALUE`.
- **Strict clients** that reject a value they don't know have to be updated, as responses can hold the new names. Say so
  in the release notes. An older Admin UI does load them: its generated `RoleType.listFromJson` skips names it doesn't
  know. Cover that with a Flutter test, so it stays true for the next role added.
- Other code built on these classes and APIs must be built against the branch and checked for anything that
  reconstructs permission lists or uses the role names.

## Admin frontend

1. Regenerate the Dart API client (`app_mr_layer`). The enum gains two values, so the exhaustive `switch` in `utils.dart`
   `RoleTypeExtensions.humanReadable` fails to compile until they are added.
2. Group permissions table (`group_permissions_widget.dart`) and service account permissions table
   (`service_account_permissions_widget.dart`): replace the "Change value / Retire" column (`permChangeValue` in
   `app_en.arb`) with "Set value" and "Retire", each with a description, also in `app_zh.arb`. Put turning roles into two
   ticks and back in one helper that both tables use: `CHANGE_VALUE` ticks both, and both ticked saves `CHANGE_VALUE`
   alone.
3. One helper each for "can set values" (`CHANGE_VALUE` or `SET_VALUE`) and "can retire" (`CHANGE_VALUE` or `RETIRE`),
   used everywhere the app looks for `RoleType.CHANGE_VALUE` today: `edit_feature_value_widget.dart` (its Retire checkbox
   needs "can retire", its "can save" test either), `strategy_card.dart`, `feature_group_settings_route.dart`,
   `feature_groups_route.dart` and `feature_group_card_widget.dart` (all "can set values").
4. `FeatureValue.retired` becomes `bool?` in the Dart client (decision 6), and `value_cell.dart` no longer compiles. Read
   a null as `false`, and check `editing_feature_value_block.dart` and `edit_feature_value_widget.dart`, which also use it.
   The editor keeps sending it. The history table uses `FeatureHistoryValue`, which doesn't change.
5. Update the retired-status tooltip text.
6. Raise the Admin UI level, on the page and on the server.

## Tests

- Spock, `mr-db-features`: for each of `CHANGE_VALUE`, `SET_VALUE` and `RETIRE` alone, and the two new ones together, what
  is allowed and refused for: changing the value, each of the three kinds of strategy, retiring, un-retiring, and
  creating a value with each of those; with and without history; and on a locked value. For creating, include `RETIRE`
  alone with a boolean, locked (allowed) and unlocked (refused), and with a string.
- Spock, `mr-db-features`: an update without `retired`, of a value that is retired and one that isn't, with and without
  history, keeps the setting, needs only `SET_VALUE`, and doesn't report `retiredUpdated`. Without history, retiring
  and un-retiring do report it, with the right previous setting, and so does creating a retired value. A create without
  it isn't retired. Responses always have it, also for a feature with no value yet.
- Spock, `mr-db-sql`: the same roles through `updateAllFeatureValuesForEnvironment`, by adding rows to
  `BulkFeatureUpdateRolesSpec` (from #1491), and through `updateAllFeatureValuesByApplicationForKey` with different roles
  in each environment. Also an update that leaves `retired` out (decision 6).
- Spock: groups and service accounts save and return each new role; someone who is not an admin can't grant them; and
  feature groups can be edited with `SET_VALUE` and not with `RETIRE`.
- Spock: who is given a service account's SDK URLs, for a person and an account with each of `CHANGE_VALUE`, `SET_VALUE`,
  `RETIRE`, and both new roles.
- Spock, Edge and `TestSDKFeatureUpdateService`: a service account with `SET_VALUE` can set a value, one with `RETIRE`
  alone can't, and neither can retire.
- Flutter: the helper that turns roles into ticks and back, for every combination; both permission tables; and the
  feature editor for someone with each role alone.
- e2e-sdk cucumber (`adks/e2e-sdk`): the existing `@retired`/service account steps in `service_accounts.ts` and
  `group.ts` pass `CHANGE_VALUE`; add scenarios for a group with `RETIRE` only and `SET_VALUE` only, and check the
  test SDK still cannot retire.
- Playwright (`adks/admin-ui-e2e`): update `group-permissions.spec.ts`, `people-permissions.spec.ts`,
  `server-permissions.spec.ts` and `lock-permissions.spec.ts` for the new columns. Add both roles to the two role
  unions in `tests/support/mr.ts` (the environments given to `setGroupRoles`, and the service account permissions), and
  to the `sa-permission-{environment name}-{...}` ids in `README.adoc`.

## Documentation

- In `docs/modules/ROOT/pages`, these say retiring needs `CHANGE_VALUE`: `service-accounts.adoc` (line 29),
  `features.adoc` (line 44) and `users.adoc` (line 80). Change them, and add both new roles to the permission lists
  in the first and last. `capabilities-explained.adoc` (line 151, updating from a test) and `feature-groups.adoc` (line
  48) say that setting values needs `CHANGE_VALUE`: say that `SET_VALUE` is enough. `troubleshooting.adoc` only shows
  example output and stays as it is. Use ordinary example data in user facing docs.
- Release notes:
  - the two new roles, and that `CHANGE_VALUE` still allows both;
  - don't use the new roles until every server has been upgraded;
  - an update that leaves `retired` out no longer un-retires the value, so a script that relied on that has to send
    `false`;
  - strict clients may need updating to read the new names;
  - `retired` can be null in the API, so a client generated from it has an optional field there. Responses always have it.

## Suggested order of work

0. Merge #1491 (roles for creating values, and for updating all of an environment's features), and release the forced
   reload.
1. API enum, `PersonFeaturePermission`, `UpdateFeatureApi`, Edge and feature group checks, with Spock tests first.
2. Admin frontend and Flutter tests.
3. e2e-sdk and Playwright updates.
4. Docs and release notes.

## Open questions

- Is the old `io.featurehub.db.model.RoleType` really dead, as it appears?
- Should a person who may only retire be able to un-retire? This plan says yes (same permission both ways).
