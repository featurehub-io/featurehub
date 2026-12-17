# Release Automation Plan (GitLab CI)

Status: **plan / proposal**, nothing here is implemented yet.

This document takes the existing manual release checklist and works out how much of it can run as
GitLab CI pipelines. The process is the same whether we release from `main` or from a `release/X.Y`
branch. The pipeline uses whichever branch it is started on.

## 1. Current manual process (summary)

| # | Step | Where it happens today |
|---|------|------------------------|
| 1 | Tidy GitHub issues/PRs: everything customer-facing has a milestone; internal work is left out | GitHub UI |
| 2 | Decide patch / minor / major; highlight breaking changes in the release notes | Human judgement |
| 3 | Pre-release PR: `current-rc.txt` → `X.Y.Z-RCn`, `docs/antora.yml` version + `prerelease: -rc`, `docs/antora-playbook.yml` | Hand edit + PR |
| 4 | Package the RC (`pipeline/app-prerelease-pipeline/prerelease.sh`) and do a quick manual UI check (there are no UI tests) | Local / Cloud Build |
| 5 | Release PR: `current-rc.txt` → `X.Y.Z`, `antora.yml` version matches, `prerelease` commented out, run `backend/publish-apis.sh` to lock any changed APIs. One commit, reviewed, merged | Hand edit + PR |
| 6 | Tag the merge commit `vX.Y.Z` and create the GitHub release with notes | GitHub UI |
| 7 | `backend/release.sh`: multi-arch build, pushed to Docker Hub with the `latest` tag | Local, interactive (`read -p`) |
| 8 | Update the "current version" in the cloud bucket (`infra/api-bucket/files/releases.json` → `latest`, served from `api.dev.featurehub.io`) | Hand edit + upload |
| 9 | Post-release PR: `current-rc.txt` → next `-RC`, `antora.yml` → next version with `prerelease: -rc` back in, add `vX.Y.Z` to `antora-playbook.yml` tags | Hand edit + PR |
| 10 | Helm: bump `Chart.yaml` `version` (e.g. 4.3.0 → 4.3.1) and `appVersion` in `featurehub-helm` | Hand edit + PR in another repo |

The docs have one hard ordering rule: **the `vX.Y.Z` tag must point at a commit where `antora.yml` names
the full release with `prerelease` commented out.** The commit that adds the tag to the playbook comes
after that. The previous release did it this way (`6a6399b3` "Release for 1.10.1" is tagged `v1.10.1`,
and `3e92beca` "post release updates" comes after it). The automation has to keep that order.

## 2. What can and cannot be automated

| Step | Automate? | Notes |
|------|-----------|-------|
| 1 Issue tidy-up | **Partly** | A job can *report* problems: merged PRs and closed issues since the last tag with no milestone, and milestoned items with no customer-facing label. A human still decides what counts as "internal". |
| 2 Version choice | **Partly** | Suggest one from labels (`major`/`minor`/`patch`, plus a new `breaking` label), the same way `release-drafter.yml` resolves versions today. A human confirms it as a pipeline input. Breaking-change items go into their own section at the top of the release notes. |
| 3 Pre-release PR | **Yes** | Deterministic file edits, then a PR opened with `gh pr create`. |
| 4 Package RC | **Yes** (build) / **No** (UI check) | The build, tests and image push run unattended. The UI check stays a manual gate: a `when: manual` "RC approved" job. |
| 5 Release PR | **Yes** | File edits + `publish-apis.sh` + one commit + PR. A human still reviews and merges. |
| 6 Tag + GitHub release | **Yes** | Tag the merge commit, then `gh release create` with notes built from the milestone (or by promoting the release-drafter draft). |
| 7 Docker release | **Yes** | Needs `release.sh` to accept a non-interactive flag (see §5). |
| 8 Bucket "latest" | **Yes** | Update `releases.json` and `gcloud storage cp` it to `gs://featurehubapidocs`. Optional release-notes text for the *previous* version stays manual (e.g. the 1.10.0 "unstable" note). |
| 9 Post-release PR | **Yes** | Deterministic. The next version defaults to the next minor (`1.10.1` → `1.11.0-RC`, matching history). It can be overridden. |
| 10 Helm bump | **Yes** | Opens a PR in `featurehub-helm`. `values.yaml` image tags are empty and follow `appVersion`, so only `Chart.yaml` changes. A chart version bump (patch/minor) can be overridden if the chart itself changed. |

Overall, about 80% of the mechanical work can be automated. Three things stay human: deciding
what is customer-facing, the RC look-and-feel check, and approving/merging each PR. We rely on the
e2e SDK suite (`adks/e2e-sdk`) for behavioural coverage, so it runs as a required stage before any RC is published.

## 3. Proposed pipelines

All pipelines run on whichever ref they were started from (`main` or `release/*`). Version
calculations always start from `current-rc.txt` on that ref.

### Pipeline A: `prepare-rc` (manual, web-triggered)

Inputs: `BUMP` = `patch|minor|major|auto` (default `auto`), `RC_NUMBER` (optional).

1. **milestone-report**: query GitHub (`gh api`) for merged PRs and closed issues since the last
   `v*` tag. Fail with a list if any customer-facing item has no milestone, or if milestone items
   are still open. A `ALLOW_UNTIDY=true` override exists for emergencies.
2. **resolve-version**: compute `X.Y.Z` from the last tag + `BUMP` (or labels when `auto`), and
   `RCn` (next RC for that version, starting at RC1).
3. **release-notes-draft**: build markdown from the milestone, grouped by the existing
   release-drafter categories, with a **⚠️ Breaking changes** section for items labelled `breaking`.
   Saved as a job artifact and pushed to the GitHub draft release.
4. **open-prerelease-pr**: on a branch `release-prep/X.Y.Z-RCn`, set `current-rc.txt`, `docs/antora.yml`
   (`version: X.Y.Z`, `prerelease: -rc` uncommented) and the playbook if needed, then open a PR.

### Pipeline B: `package-rc` (automatic on merge)

Trigger: a push to `main`/`release/*` that changes `current-rc.txt` **and** the value contains `-RC`.

1. tiles (`pom-first.xml`), full build + unit tests (`build_all_and_test.sh`)
2. admin frontend build
3. **multi-arch RC images** pushed to Docker Hub (the `prerelease.sh` logic: never tags `latest`)
4. **e2e** against a party-server started from the RC image (`adks/e2e-sdk`, `run.sh`)
5. **rc-ui-check** (`when: manual`): the person who did the UI check presses it. That marks the RC
   approved and posts a comment on the milestone/release draft.

Rebuilding RC n+1 only takes Pipeline A with the same version (it bumps `RCn`) and a merge.

### Pipeline C: `prepare-release` (manual, only after an approved RC)

Inputs: none (the version comes from `current-rc.txt` with `-RCn` stripped).

1. Check that the current RC's `rc-ui-check` job succeeded (GitLab API) unless `FORCE=true`.
2. Set `current-rc.txt` → `X.Y.Z`. In `docs/antora.yml` set `version: X.Y.Z` and comment out `#prerelease: -rc`.
3. Run `backend/publish-apis.sh`. If `infra/api-bucket/files` changes, those files go into the same
   commit (this is the one place the release process is allowed to touch them).
4. One commit, `Release for X.Y.Z`, with the release-notes draft as the body. Open the PR.

### Pipeline D: `publish-release` (automatic on merge of the release commit)

Trigger: a push that changes `current-rc.txt` to a value with **no** `-`.

1. **guard**: confirm `docs/antora.yml` has `version == current-rc.txt` and `prerelease` commented out.
   If not, fail before tagging (this protects the docs ordering rule).
2. **tag**: create `vX.Y.Z` on this exact commit and push it.
3. **docker-release**: `release.sh --yes X.Y.Z` (multi-arch, tags `latest`).
4. **github-release**: `gh release create vX.Y.Z --notes-file notes.md` (or promote the release-drafter
   draft). Mark it `--latest`.
5. **bucket**: update `releases.json` (`latest: X.Y.Z`, append the version) and upload it to `gs://featurehubapidocs`.
   The changed file is carried into the post-release PR so git and the bucket stay in sync.
6. **open-postrelease-pr**: `current-rc.txt` → next version `-RC` (default next minor). Set `antora.yml`
   to the next version with `prerelease: -rc` uncommented. Add `vX.Y.Z` to `antora-playbook.yml` tags.
   Include `releases.json`. Merging it triggers `adocs-build.yml`, which publishes the release docs as
   `latest` and a new RC docs set.
7. **open-helm-pr**: in `featurehub-helm`, bump `helm/featurehub/Chart.yaml` `version` (patch by default)
   and set `appVersion: "X.Y.Z"`. Open the PR there.

Steps 3–5 have no dependencies on each other and can run in parallel after the tag. The two PR jobs run only
after all of them succeed.

### Flow

```
prepare-rc (manual) ─▶ PR ─▶ merge ─▶ package-rc ─▶ e2e ─▶ [manual UI check] ─┐
        ▲                                                                       │
        └──────────── problems found: next RC ◀────────────────────────────────┤
                                                                                ▼
                                       prepare-release (manual) ─▶ PR ─▶ merge ─▶ publish-release
                                                                                     ├─ tag vX.Y.Z
                                                                                     ├─ docker (latest)
                                                                                     ├─ GitHub release
                                                                                     ├─ bucket latest
                                                                                     ├─ post-release PR
                                                                                     └─ helm PR
```

## 4. Infrastructure and secrets

The source of truth is GitHub (`featurehub-io/featurehub`). GitLab runs CI against a pull mirror
(or as a "CI/CD for external repo" project). The current Cloud Build files in `pipeline/` can stay
until GitLab has taken over.

| Secret / resource | Used by |
|-------------------|---------|
| `GITHUB_TOKEN` (fine-grained: contents + PR write on `featurehub` and `featurehub-helm`, issues read) | milestone report, PRs, tag push, GitHub release |
| `DOCKERHUB_USER` / `DOCKERHUB_TOKEN` | RC and release images |
| GCP workload identity / SA with `storage.objects.create` on `featurehubapidocs` | bucket update |
| Maven cache (GitLab cache or existing `demohub-build-cache` bucket) | build speed |
| Runner with Docker buildx + QEMU (or native arm64 + amd64 runners) | multi-arch images |

Release jobs (C and D) should be **protected**: they run only on protected branches, and only
maintainers can trigger them or approve the manual jobs.

## 5. Code changes needed before the pipelines can work

1. `backend/release.sh`: add a `--yes`/`CI=true` path that skips the `read -p` prompt.
2. `pipeline/app-prerelease-pipeline/prerelease.sh`: uses `[[ ]]` under `#!/bin/sh`, so switch to `bash`.
3. A small `release-tool` script (bash + `yq`/`jq`, or a short Kotlin/TS script) to hold the
   version maths and file edits (`current-rc.txt`, `antora.yml` comment toggling, playbook tag insert,
   `releases.json`, `Chart.yaml`). Pipelines and humans then share one implementation, and it can be
   run locally with `--dry-run`.
4. GitHub labels: add `breaking`. Use the existing release-drafter categories for "customer-facing",
   and add an `internal` label to exclude items explicitly.
5. `.gitlab-ci.yml` with the four pipelines, using `rules:` on `$CI_PIPELINE_SOURCE` and `changes:` to
   `current-rc.txt` for the automatic ones.

## 6. Suggested rollout

1. **Phase 1, scripts only:** build the `release-tool` and fix `release.sh`. Use them by hand for one
   release. This gives most of the reduction in errors with no CI risk.
2. **Phase 2, A + B:** automate RC preparation and packaging, keeping the manual UI gate.
3. **Phase 3, C + D:** automate the release itself, with the tag guard. Run the first one with D's
   publishing jobs set to `when: manual` and watch them.
4. **Phase 4:** the Helm PR and the milestone report become required, and the Cloud Build pipelines are retired.

## 7. Open questions

- Is the bucket upload of `releases.json` done by `gcloud storage cp` today, or by something else?
  The Pulumi stack in `infra/api-bucket` only creates the bucket.
- Should the post-release default be next minor (current practice) or next patch on `release/*` branches?
  Proposal: next minor on `main`, next patch on `release/*`.
- Should the per-API `releases.json` files changed by `publish-apis.sh` also be uploaded by the bucket
  job, or does that stay a separate step?
- GitLab mirror vs GitHub Actions: almost all of this would also work as GitHub Actions. GitLab is assumed here
  as requested.
