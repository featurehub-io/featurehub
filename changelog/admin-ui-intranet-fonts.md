---
type: breaking
---
The version of the Admin UI for networks without internet access is now in images of its own: `mr-internal`,
`party-server-internal`, `party-server-ish-internal` and `maintenance-responder-internal`. The normal images no longer
have it. If you set `web.asset.location=/var/www/html/intranet`, change to the `-internal`
image and remove the setting. The new images also come with the fonts for languages such as Thai, Chinese, Japanese and
Korean, and for symbols and emoji, which were shown as empty boxes without internet access.
