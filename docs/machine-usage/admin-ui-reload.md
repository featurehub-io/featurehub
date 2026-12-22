# Making an old Admin UI page reload

An Admin UI page can stay open for days, through an upgrade of the server. Usually that is fine. When it isn't, because
the old page would lose or damage something, the server can make it reload. Nothing happens on an ordinary release.

## How it works

- The page has a level, `adminUiLevel` in `admin-frontend/open_admin_app/lib/api/admin_ui_level.dart`.
- The server has the lowest level it works with, `AdminUiLevelFilter.MINIMUM_LEVEL` in `backend/mr`. It is in every
  `/mr-api` response, as the header `X-FH-Admin-UI-Minimum`.
- A page below that level is covered by a message asking the person to reload. They can still see what was on the page,
  but not use it.
- A panel that closes when it is saved should do so with `closeAfterSave`. It stays open if the save is refused because
  the page is too old, so what was typed isn't lost.
- The page sends its level with every request, as baggage: `x-fh-admin-ui=1`. The server refuses anything but a read
  from a page that is too old, with a 412, in case it is saved before the page has noticed.
- If the page is still too old after reloading, the message says so. This happens part way through a rolling upgrade, or
  when the Admin UI is hosted separately and hasn't been upgraded.

## When to raise it

Raise both numbers, to the same new value, in the change that makes older pages unsafe. For example, when an old page
would save back an object without something it doesn't know about. Don't raise them for a new feature an old page just
doesn't show.

A test in `AdminUiLevelFilterSpec` fails if the server's number is higher than the Admin UI's, as nobody could then use
it.

## What it doesn't cover

- Pages from before this was added send no level and don't know the header. The server can't tell them from a script, so
  they carry on as before.
- Scripts and other API clients send no level, and are never refused.
- An app that wraps this Admin UI in its own `MaterialApp` has to pass `adminUiReloadBuilder` as its `builder`, or the
  message is never shown.
