---
type: bugfix
---
SCIM changes made at the same moment now take turns instead of undoing each other:
- someone an admin adds to a group by hand, while their directory group lets them go, stays in the group, and adding
  someone by hand as a directory group puts them there for the first time no longer fails;
- a group can't become a group member manager group, and a group mapping switch can't be turned off, while a
  directory group mapping that the switch doesn't allow is being made;
- two directory groups adding the same person no longer deadlock on PostgreSQL;
- creating a personal access token or an MCP session for someone, while a directory group changes them, no longer
  deadlocks, and nor does an admin creating a token of their own while making an admin service account;
- making a portfolio, making a group, resetting someone's password or saving system settings, while a directory group
  changes the person doing it, no longer deadlocks, and nor does resetting an admin service account's token as a notice
  about it expiring is written;
- someone whose directory group stops them being a superuser, just as a portfolio's admin group is made, isn't left in it;
- creating or changing an active person through SCIM now waits for the organisation, so an organisation's SCIM changes to
  active people take turns, and no longer deadlock with a directory group change or a seat cap saved meanwhile;
- the configuration docs now say that FeatureHub needs read committed isolation (the connection pool's default), and
  what goes wrong under `REPEATABLE READ`.
