---
type: improvement
---
The Users page of the Admin UI can show only the people who are active, waiting to register, or deactivated. Picking
someone opens their details beside the list, where you can add them to and remove them from groups (and undo it), copy or
renew their registration link, and deactivate or activate them. In the Management API, `GET /mr-api/person` has a `status`
filter, and gives each person's `status` when you ask for `countGroups=true`.
