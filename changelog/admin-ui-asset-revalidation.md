---
type: bugfix
---
After an upgrade, browsers no longer go on using the previous version's Admin UI files (such as its icons, which then
went missing) for up to 10 days. The Admin UI's files are now sent with `Cache-Control: no-cache` and with
`Last-Modified` and `ETag` headers, so a browser checks its copy each time and is answered 304 when it is current.
`cache-control.web.other` still sets something else.
