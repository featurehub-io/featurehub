---
type: improvement
---
The Portfolios page of the Admin UI opens faster when there are many portfolios or applications, as it only asks how many
applications and groups each portfolio has. In the Management API, the list of portfolios (`GET /mr-api/portfolio`) has these
as `applicationCount` and `groupCount` when you ask for them with `includeCounts=true`. Applications are only counted if you
can see them.
