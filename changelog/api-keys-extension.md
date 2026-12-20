---
type: feature
---
The API Keys page loads its service accounts from a new Admin API operation, `GET /mr-api/portfolio/{id}/api-keys`, which also returns settings that can adjust the page. Apps that build on the Admin UI can add a header, a column, expandable row details and key tooltips to the page through `WidgetCreator.apiKeysExtension`. Edge's usage statistics now say whether each request used the client-evaluated or the server-evaluated API key.
