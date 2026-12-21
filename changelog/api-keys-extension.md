---
type: feature
---
The API Keys page loads its service accounts from a new Admin API operation, `GET /mr-api/portfolio/{id}/api-keys`, which also returns settings that can adjust the page (Admin API 1.3.2). If you serve the Admin UI separately from the Management Repository, upgrade the Management Repository first. Apps that build on the Admin UI can add a header, a column, expandable row details and key tooltips to the page through `WidgetCreator.apiKeysExtension`. Edge's usage statistics now say whether each request used the client-evaluated or the server-evaluated API key. Listing a portfolio's service accounts is now refused (403) to people who are neither in one of its groups nor a superuser.
