# release-ready

Gets the repository ready to release the version in `current-rc.txt`. Run it from a `release/x.y.z` branch, review
the result and commit it. It needs Python 3.8 or later, and Maven for the API step. It commits nothing.

```sh
python3 tools/release-ready/release_ready.py              # all of it
python3 tools/release-ready/release_ready.py --no-publish # without running backend/publish-apis.sh
```

What it does, in order:

1. `current-rc.txt`: `1.12.0-RC` (or `-RC1`, `-rc2`...) becomes `1.12.0`.
2. `docs/antora.yml`: the `prerelease:` line is commented out, and `version:` is set to the release.
3. `docs/antora-playbook.yml`: `v1.12.0` is added to the list of tags the docs are built from.
4. Runs `backend/publish-apis.sh`. For each API whose `infra/api-bucket/files/<api>/releases.json` gains a version,
   the version in its source yaml is raised to the next patch, so the next build is not the version just published:

   | API       | source                                      | published to                           |
   |-----------|---------------------------------------------|----------------------------------------|
   | edge      | `backend/edge-api/sse-api.yaml`             | `infra/api-bucket/files/edge`          |
   | mrapi     | `backend/mr-api/mr-api.yaml`                | `infra/api-bucket/files/mrapi`         |
   | messaging | `backend/messaging-api/messaging-api.yaml`  | `infra/api-bucket/files/messaging`     |
   | webhooks  | `backend/enricher-api/enricher-api.yaml`    | `infra/api-bucket/files/webhooks`      |

5. Every file in `changelog/` (see `changelog/README.md`) goes into `CHANGELOG.md` under `## 1.12.0`, grouped by type,
   and the files are deleted.

If publishing the APIs fails, or is stopped (Ctrl-C), `current-rc.txt`, `docs/antora.yml`, `docs/antora-playbook.yml`
and the changelog entries are left as they were, but some APIs may already have published: check `git status` under
`infra/` and `backend/`, and undo what it shows. `git checkout -- infra backend` puts back the changed files. The files
the publish added are under `infra/api-bucket/files`: see what `git clean -nd infra/api-bucket/files` would remove, then
remove them with `git clean -fd infra/api-bucket/files`. Then run it again.

Everything it can check is checked (the version, every changelog entry, that `CHANGELOG.md` has no section for the
version yet) before it changes anything, so a mistake in an entry does not leave a half-done release. It does not
touch `infra/api-bucket/files/releases.json` (the product version list); that is changed after the release is out.

The release pull request itself adds no changelog entry, so use a `release/` branch name; those are exempt from the check.

Tests: `python3 -m unittest test_release_ready` from this directory.
