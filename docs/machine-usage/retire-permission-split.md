# Splitting CHANGE_VALUE into setting a value and retiring it

Status: plan for review, nothing is implemented. Findings below were read from the code on `main`, and checked again on
28 December 2026, after environment policies, copy strategies, scheduled rollouts and the MCP tools were merged. It is
planned for 1.12.0.

## Why

Retiring a feature value in an environment makes the SDKs stop seeing it, so an application falls back to the code's
default. That is a different act from setting its value, and today it needs `CHANGE_VALUE`. We want separate
environment permissions, so a group or service account can be allowed to do one and not the other.

Both directions are wanted: someone who can set values but must not retire (retiring a production flag removes it
from every SDK), and someone who can retire stale flags but must not set values.

## How it works today

- The environment permission enum is `RoleType` (`READ`, `LOCK`, `UNLOCK`, `CHANGE_VALUE`, `EXTENDED_DATA`), defined
  in `backend/mr-api/end2end-common.yaml` and generated into Java, Dart and the test SDK client. There is a second,
  older enum in `backend/mr-db-api/src/main/java/io/featurehub/db/model/RoleType.java` (no `EXTENDED_DATA`). It is dead:
  only a commented-out import in `ApplicationSqlApi` refers to it. Delete it with that import.
- Stored as comma separated strings: `fh_acl.roles` (group permissions per environment, `varchar(255)`) and
  `fh_service_account_env.permissions` (service account permissions, `varchar(200)`). Adding either new name fits easily.
- `ConvertUtils.splitEnvironmentRoles` silently drops names it does not know, so an old server can read a new value.
- `PersonFeaturePermission.hasChangeValueRole()` is the single check used by the write paths. Retire is gated by it in
  `UpdateFeatureApi.updateSelectivelyRetired` (history aware update) and in `updateFeatureValue` (value with no
  history, the path the test SDK uses).
- Every feature has a value in every environment from when it is created. A value that is still missing (in older data) is
  made by `UpdateFeatureApi.updateMissingFeatureValueForEnvironment` as the environment's policy says, which needs no
  permission of the person's, and what they sent is then applied and checked as an update. So nothing sets `retired` or
  strategies on a create any more. (`onlyCreateFeatureValueForEnvironment`, which an earlier version of this plan covered,
  has gone.)
- An environment's policy can make new values start locked, retired or both. It never changes a value that exists.
- `retired` defaults to `false` in the API, so a client that leaves it out when it updates a retired value is asking to
  un-retire it.
- Superusers and portfolio admins get `RoleType.values()` / `RoleType.entries` in `EnvironmentSqlApi.personRoles` and
  `ApplicationSqlApi`, so they pick up new roles automatically.
- Edge test SDK `PUT` (`FeatureUpdate.kt`) never sends `retired`, and `TestSDKFeatureUpdateService` keeps the stored
  value, so it cannot retire.
- Copying strategies to an environment (`CopyStrategiesSqlApi`) and scheduled rollouts (`ScheduledRolloutPermissions`)
  need `CHANGE_VALUE`, through `hasChangeValueRole()`. Neither changes `retired`.
- The MCP tools `set_feature_value`, `set_strategy_value` and `retire_feature` call the same API as the Admin UI, with the
  person's own roles, and send the whole value as it was read with one thing changed. Retiring is already a tool and a
  skill of its own, for both retiring and bringing back.
- MR sends Dacha and Edge a service account's roles as they are stored. Dacha treats an empty list as no access, and uses
  `EXTENDED_DATA` to decide whether to send feature properties. Edge uses `CHANGE_VALUE`, `LOCK` and `UNLOCK`, for the
  test SDK `PUT` only. Neither has a use for a role that only retires.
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

The Admin UI shows two permissions, "Set value" and "Retire", and never `CHANGE_VALUE` as a third. With both on it saves
`CHANGE_VALUE` alone, with one on it saves that role alone, and it never saves `CHANGE_VALUE` with either of the others.
The API accepts any combination, and a person can do whatever any of their roles allows.

## Decisions

1. **Decided.** Keep `CHANGE_VALUE` as both, with a separate role for each half, and no migration.
2. Names: `SET_VALUE` and `RETIRE`. `CHANGE` was considered, and is too easily confused with `CHANGE_VALUE`.
3. Both new roles imply `READ` like the others: `ConvertUtils` already adds `READ` when any role is present.
4. `LOCK`, `UNLOCK` and the application's `FEATURE_CREATE` don't allow retiring. `FEATURE_EDIT_AND_DELETE` (archive the
   whole feature) stays separate. So creating a feature doesn't let someone un-retire its value where the environment's
   policy starts values retired.
5. Locked values stay protected: retiring a locked value is still refused unless it is unlocked in the same update. That
   includes a missing value that the environment's policy makes locked.
6. **Decided.** An update that leaves `retired` out keeps the current setting. Today it un-retires the value, and someone
   with `SET_VALUE` alone would have that whole update refused. So `retired` becomes nullable with no default in the API,
   and a missing one is read as "leave it as it is". That includes the first change to a value: if the environment's policy
   made it start retired, it stays retired until someone who can retire sends `false`. Clients generated from the API as it
   is now fill in `false` themselves, so for them nothing changes until they are generated again. Until then, a first
   change they make with `SET_VALUE` alone to a value that started retired is refused, as it asks to un-retire it.
7. **Decided.** `RETIRE` allows un-retiring as well as retiring, as the MCP `retire_feature` tool does.
8. **Decided.** This is released in 1.12.0, the first release with the forced reload of old Admin UI pages. Waiting a
   release would only help pages left open from 1.11 or earlier (see "Compatibility"). It wouldn't help other API clients,
   which are never made to reload. Scheduled rollouts are also new in 1.12.0, so no released server runs them without
   knowing the new roles.
9. **Decided.** Where the Admin UI gives access as levels (such as View, Change and Manage), Change and Manage keep
   `CHANGE_VALUE`, and one of the new roles without the other is a custom mix. There are no new levels.
10. **Decided.** Dacha and Edge are never sent the new roles. MR sends them only what they act on: `SET_VALUE` goes as
    `CHANGE_VALUE`, which means the same to Edge, and `RETIRE` is left out (backend item 12). So Dacha, and
    an Edge that asks Dacha, don't change, and older ones work with a service account that has the new roles. `edge-rest`
    reads the database itself, so it makes the same change as MR.

## Backend changes

1. `end2end-common.yaml`: add `SET_VALUE` and `RETIRE` to `RoleType`. Rebuild `mr-api`. Check `merge-yaml-plugin` lists
   need no change (only the component file changes; never edit `final.yaml`). Do not touch `infra/api-bucket/files/`.
2. `PersonFeaturePermission`:
   - `hasChangeValueRole()` becomes `CHANGE_VALUE` or `SET_VALUE`, so every check of values and strategies that uses it
     accepts the new role;
   - add `hasRetireRole()`, which is `CHANGE_VALUE` or `RETIRE`;
   - `hasWriteRole()` accepts both new roles. It gates creating and updating, for one value and for all of an
     environment's values, and making a missing value.
3. `UpdateFeatureApi`: `retired` moves to `hasRetireRole()` in `updateSelectivelyRetired` and in `updateFeatureValue`. The
   latter has one check for the value, strategies and `retired` together, so it has to be split in two. Strategies of all
   three kinds stay on `hasChangeValueRole()`.
4. Review the other `hasChangeValueRole()` call sites in `UpdateFeatureApi`. Each must be confirmed not to reject a
   request that only changes retired: the Admin UI sends the whole value, so someone with `RETIRE` alone who sends an
   unchanged value must not be refused for "changing" it. Unchanged numbers and strategies written another way are already
   accepted from someone who can only lock or unlock, so this should only need tests.
5. Two places in MR look for `RoleType.CHANGE_VALUE` directly, and must accept `SET_VALUE`: `TestSDKFeatureUpdateService`
   (setting a value from the test SDK, which checks the stored roles again after Edge has) and
   `FeatureGroupResource.allowedCreatePermissionsOnEnvironment` (feature groups set values). `RETIRE` gives neither.
   `FeatureUpdate.kt` in Edge also looks for it, and stays as it is (item 12).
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
   - `updateMissingFeatureValueForEnvironment` already keeps what the policy set when `retired` is null. Its `keepRetired`
     parameter, for the test SDK, may then not be needed.
   - `publishFirstRecord` builds the message for an update without history from `featureValue.retired` as it is, and always
     gives `false` as the previous setting. It has to compare the saved setting with the stored one, noted before
     `updateFeatureValue` changes it. Using the saved setting alone would report `retiredUpdated` for every such update of a
     value that was already retired.
10. Messages and API descriptions that name `CHANGE_VALUE` as what is needed have to say that `SET_VALUE` is enough:
    `CopyStrategiesSqlApi`, `copy-strategies.yaml`, `ScheduledRolloutPermissions.lacking` and `scheduled-rollout.yaml`. The
    checks themselves follow from item 2.
11. MCP: no new checks. The policy's AI setting, and the skills, apply on top of the person's roles as they do now.
12. The roles sent to Dacha and Edge (decision 10): one helper in `Conversions` turns the stored roles into the ones
    to send:
    - `SET_VALUE` becomes `CHANGE_VALUE`, once if both are stored;
    - `RETIRE` is left out;
    - `READ` is added if any role was stored. Without it, an account stored with `RETIRE` alone would be sent an empty
      list, and its keys would stop working;
    - `LOCK`, `UNLOCK` and `EXTENDED_DATA` go as they are, and no roles stays no roles.

    Two places use it: `DbCacheSource.serviceAccountPermissions`, for everything published to Dacha and written to Redis,
    and `DbDachaSqlApi.getApiKeyPermissions`, for `edge-rest`, which reads the database without Dacha. The Admin UI's API keeps
    returning the roles as they are stored, so `splitServiceAccountPermissions` itself must not change.

## Compatibility

- **Existing groups, service accounts and scripts** use `CHANGE_VALUE`, which old and new servers and clients all
  understand in the same way. Servers can be upgraded one at a time.
- **An old Admin UI page, server or script that saves a whole permission list** leaves out names it doesn't know. A
  group or service account holding only `SET_VALUE` or `RETIRE` loses it. That takes access away and never gives any, and
  only happens once someone has started using the new roles; an admin can grant it again. Release notes: don't use the
  new roles until every server has been upgraded.
- **Old Admin UI pages** are made to reload, by raising the Admin UI level in this change (see `admin-ui-reload.md`). That
  can't reach a page left open from 1.11 or earlier, which doesn't have the forced reload. If it saves the permissions of a
  group or service account that has one of the new roles, that role is lost, as above. Release notes: refresh any open
  Admin UI pages before using the new roles.
- **Scheduled rollouts** are applied with the current roles of whoever enabled them. A server that doesn't know `SET_VALUE`
  would find that person lacks permission, and pause the rollout. No released server is like that (decision 8), but one
  built from `main` before this change is.
- **An old page used by someone who only has a new role** shows them the feature as read only until it is reloaded.
- **Old Dacha and Edge** never see the new names, as MR turns them into the roles they know (decision 10). They can be
  upgraded before or after MR.
- **An old `edge-rest`** reads the stored roles from the database itself, and drops the names it doesn't know. Features are
  still served, but a service account that only has `SET_VALUE` can't set a value through it. It takes nothing away for
  good, and is one of the servers to upgrade before using the new roles. Say so in the release notes, as `edge-rest` can be
  deployed apart from MR.
- **Strict clients** that reject a value they don't know have to be updated, as responses can hold the new names. Say so
  in the release notes. An older Admin UI does load them: its generated `RoleType.listFromJson` skips names it doesn't
  know. Cover that with a Flutter test, so it stays true for the next role added.
- Other code built on these classes and APIs must be built against the branch and checked for anything that
  reconstructs permission lists or uses the role names.

## Admin frontend

1. Regenerate the Dart API client (`app_mr_layer`). The enum gains two values, so the exhaustive `switch` in `utils.dart`
   `RoleTypeExtensions.humanReadable` fails to compile until they are added.
2. Wherever permissions are given to groups (`group_permissions_widget.dart`) and service accounts
   (`service_account_permissions_widget.dart`): replace "Change value / Retire" (`permChangeValue` in `app_en.arb`) with
   "Set value" and "Retire", each with a description, also in `app_zh.arb`. Put turning roles into the two and back in one
   helper that both use: `CHANGE_VALUE` turns both on, and both on saves `CHANGE_VALUE` alone. These screens are likely to be
   redesigned around levels, so agree which lands first. Whichever way they are shown:
   - a list made from `RoleType.values` must leave out `CHANGE_VALUE`, or it offers three permissions that overlap;
   - a level is found from what the roles allow, so `SET_VALUE` with `RETIRE` is the same as `CHANGE_VALUE` (decision 9);
   - a warning about giving more access compares what the roles allow, not their names: going from `CHANGE_VALUE` to
     `SET_VALUE` gives less.
3. One helper each for "can set values" (`CHANGE_VALUE` or `SET_VALUE`) and "can retire" (`CHANGE_VALUE` or `RETIRE`),
   used everywhere the app looks for `RoleType.CHANGE_VALUE` today: `edit_feature_value_widget.dart` (its Retire checkbox
   needs "can retire", its "can save" test either), `strategy_card.dart`, `feature_group_settings_route.dart`,
   `feature_groups_route.dart`, `feature_group_card_widget.dart` and `copy_draft.dart` (all "can set values").
4. `FeatureValue.retired` becomes `bool?` in the Dart client (decision 6), and `value_cell.dart` no longer compiles. Read
   a null as `false`, and check `editing_feature_value_block.dart` and `edit_feature_value_widget.dart`, which also use it.
   The editor keeps sending it. The history table uses `FeatureHistoryValue`, which doesn't change.
5. Update the retired-status tooltip text.
6. Raise the Admin UI level, on the page and on the server.

## Tests

- Spock, `mr-db-features`: for each of `CHANGE_VALUE`, `SET_VALUE` and `RETIRE` alone, and the two new ones together, what
  is allowed and refused for: changing the value, each of the three kinds of strategy, retiring and un-retiring; with and
  without history; on a locked value; and on a missing value, in environments whose policy starts values locked, retired
  or neither.
- Spock, `mr-db-features`: an update without `retired`, of a value that is retired and one that isn't, with and without
  history, keeps the setting, needs only `SET_VALUE`, and doesn't report `retiredUpdated`. Without history, retiring
  and un-retiring do report it, with the right previous setting. A first change without it leaves a value that started
  retired as it is. Responses always have it, also for a feature with no value yet.
- Spock, `mr-db-sql`: the same roles through `updateAllFeatureValuesForEnvironment`, by adding rows to
  `BulkFeatureUpdateRolesSpec`, and through `updateAllFeatureValuesByApplicationForKey` with different roles
  in each environment. Also an update that leaves `retired` out (decision 6).
- Spock: groups and service accounts save and return each new role; someone who is not an admin can't grant them; and
  feature groups can be edited with `SET_VALUE` and not with `RETIRE`.
- Spock: who is given a service account's SDK URLs, for a person and an account with each of `CHANGE_VALUE`, `SET_VALUE`,
  `RETIRE`, and both new roles.
- Spock: copying strategies, and enabling and running a scheduled rollout, work with `SET_VALUE` (and `UNLOCK` and `LOCK`
  where they are needed) and not with `RETIRE`.
- Spock, MCP tools (`McpToolsDatabaseSpec`): someone with `SET_VALUE` alone can set a value and a strategy's value but not
  retire, and someone with `RETIRE` alone the reverse, for each type of feature.
- Spock, `TestSDKFeatureUpdateService`: a service account with `SET_VALUE` can set a value, one with `RETIRE` alone can't,
  and neither can retire.
- Spock, the roles sent to Dacha and Edge (item 12), in `DbCacheSourcePublishableSpec` and `DbDachaSqlApiSpec`: each new
  role alone, both together, `SET_VALUE` with `CHANGE_VALUE`, `RETIRE` alone stored without `READ` (sent as `READ`), the
  other roles unchanged, and no roles. Neither new name is ever sent.
- Flutter: the helper that turns roles into the two permissions and back, for every combination; giving permissions to
  groups and service accounts; and the feature editor and Copy strategies for someone with each role alone.
- e2e-sdk cucumber (`adks/e2e-sdk`): the existing `@retired`/service account steps in `service_accounts.ts` and
  `group.ts` pass `CHANGE_VALUE`; add scenarios for a group with `RETIRE` only and `SET_VALUE` only, and check the
  test SDK still cannot retire. Include a service account with `RETIRE` only, which can still read features and is refused
  when it sets a value, and one with `SET_VALUE` only, which can set one.
- Playwright (`adks/admin-ui-e2e`): update `group-permissions.spec.ts`, `people-permissions.spec.ts`,
  `server-permissions.spec.ts` and `lock-permissions.spec.ts` for the new permissions. Add both roles to the two role
  unions in `tests/support/mr.ts` (the environments given to `setGroupRoles`, and the service account permissions), and
  to the `sa-permission-{environment name}-{...}` ids in `README.adoc`.

## Documentation

- In `docs/modules/ROOT/pages`, these say retiring needs `CHANGE_VALUE`: `service-accounts.adoc`, `features.adoc` and
  `users.adoc`. Change them, and add both new roles to the permission lists in the first and last.
  `capabilities-explained.adoc` (updating from a test), `feature-groups.adoc` and `strategies.adoc` (copying strategies)
  say that setting values needs `CHANGE_VALUE`: say that `SET_VALUE` is enough. `troubleshooting.adoc` only shows example
  output and stays as it is. Use ordinary example data in user facing docs.
- Release notes:
  - the two new roles, and that `CHANGE_VALUE` still allows both;
  - don't use the new roles until every server has been upgraded (including `edge-rest`), and open Admin UI pages have been refreshed;
  - an update that leaves `retired` out no longer un-retires the value, so a script that relied on that has to send
    `false`;
  - strict clients may need updating to read the new names;
  - `retired` can be null in the API, so a client generated from it has an optional field there. Responses always have it.

## Suggested order of work

#1491 (roles for creating values, and for updating all of an environment's features) and #1494 (the forced reload), which
this depended on, are merged.

1. API enum, `PersonFeaturePermission`, `UpdateFeatureApi`, the test SDK and feature group checks, and the roles sent
   to Dacha and Edge, with Spock tests first.
2. Admin frontend and Flutter tests.
3. e2e-sdk and Playwright updates.
4. Docs and release notes.

## Open questions

None. The two there were are answered above: the old `RoleType` is dead ("How it works today"), and `RETIRE` allows
un-retiring (decision 7).
