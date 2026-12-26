---
type: feature
---
The Admin UI has environment labels. Portfolio admins and superusers create, change and delete a portfolio's labels
under Portfolio Settings, Environment Labels, which shows what each label means for new features (whether their values
start locked or retired), whether environments with it are production ones, what AI assistants may change there, and
which environments have it. The portfolio's production label can't be deleted and always marks production environments.
On the Environments page, the create and edit dialogs pick an environment's labels in place of the "Mark as production
environment" checkbox, and each environment is listed with its labels and what they mean. An environment is shown as a
production one, and warned about when deleted, when one of its labels marks production environments, or when a server
of an older version marked it as one and it hasn't been given the portfolio's production label yet: editing it then
gives it that label, so it stays a production one.
