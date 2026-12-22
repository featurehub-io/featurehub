---
type: improvement
---
Listed personal access tokens now say how many whole days each has left before it expires (`daysUntilExpiry`), and
the documentation describes how an Organization Super Admin can list every token that expires within a number of days
(`GET /mr-api/access-tokens?expiresWithinDays=N`), for example from a scheduled job.
