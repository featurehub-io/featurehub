---
type: improvement
---
The list on the Groups page of the Admin UI shows how many members each group has. In the Management API, the list of a
portfolio's groups (`GET /mr-api/portfolio/{id}/group`) has this as `memberCount` when you ask for it with
`countMembers=true`.
