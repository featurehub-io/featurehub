# Changelog entries

Every pull request adds **one file** to this folder, as it is developed. The build fails if it does not
(`tools/check-changelog.sh`). When a version is released, `tools/release-ready/release_ready.py` collects every
file here into `CHANGELOG.md` under that version and deletes them, so this folder only ever holds what has not yet
been released.

## The file

Name it after the change, ending in `.md`, e.g. `personal-access-tokens.md` or `fix-1432-group-save.md`. One file per
pull request means two pull requests never edit the same file and so never conflict.

```
---
type: feature
---
Personal access tokens can be created from the profile page, with a scope and an expiry.
```

`type` is one of:

| type          | for                                                           | heading in `CHANGELOG.md` |
|---------------|---------------------------------------------------------------|---------------------------|
| `breaking`    | something existing users must change or know about to upgrade | Breaking changes          |
| `security`    | a security fix                                                | Security                  |
| `feature`     | new functionality                                             | Features                  |
| `improvement` | existing functionality made better, faster or clearer         | Improvements              |
| `bugfix`      | a defect fixed                                                | Bug fixes                 |
| `docs`        | documentation only                                            | Documentation             |
| `none`        | nothing a user would notice (build, tests, refactor)          | not listed                |

The text after the `---` is Markdown written for someone reading the release notes, not for a reviewer: say what
changed for them, not which classes moved. Keep it to a few lines. It is listed as one bullet.

Use `none` for a pull request that really changes nothing a user could see; it still needs the file, so the
decision is made on purpose. Pull requests from `release/*` and `dependabot/*` branches are exempt.
