# Third-party packages kept in this repository

The Admin app (`open_admin_app`) depends on these packages by path. Each is a copy of an open-source package that has
no release for `package:material_ui`, which Flutter 3.47 moved Material into, so they are kept here and moved over
ourselves. Each folder's `ORIGIN.md` says where it was copied from and at which commit or version, and the first
commit adding the folder holds it unchanged, so `git log -p` on the folder shows every change made to it.

| Folder | Upstream |
|---|---|
| `advanced_datatable` | pub.dev `advanced_datatable` 0.0.9 |
| `side_sheet` | github.com/israelhudson/side_sheet |
| `flutter_signin_button` | github.com/abdulhaq-e/Flutter-Sign-in-Button, branch `feat/font_awesome_upgrade` |

Keep each package's `LICENSE` with it.
