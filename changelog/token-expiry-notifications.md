---
type: feature
---
FeatureHub now tells people when a personal access token is about to expire: 30 days before, 7 days before, and once
it has expired (a token made with 30 days or less to live gets no 30-day notice, and one made with 7 days or less gets
only the expired one). A person's own tokens notify them; an Admin Service Account's token notifies the Organization Super
Admins, and the Portfolio Admins of its portfolio when it belongs to only one. Notifications are listed by the new
`GET /mr-api/notifications` endpoint (with `/count`, and `PUT .../read` and `.../dismiss` per person), and are
cleared when the token is revoked or an Admin Service Account's token is reset (a new personal token doesn't clear the
old one's: revoke the old token, or dismiss its notification). The Management Repository checks hourly on one server at a time
(`mr.notifications.interval-minutes`, `mr.notifications.token-expiry`, `mr.notifications.retain-days`). This adds
database migration 1.45 (`fh_notification`, `fh_notification_read`, `fh_job_lease`) and Management API 1.3.4.
