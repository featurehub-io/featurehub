---
type: none
---
Groundwork for connecting AI assistants through MCP: the `/mcp` endpoint and its tools (reading portfolios,
applications, environments and features; changing feature values, creating features and renaming them), and
`/.well-known/oauth-protected-resource`. `/mcp`, `/mcp/*` and `/.well-known/*` are now routed to the server, so a
`jersey.prefixes` setting that overrides the defaults needs them added. Nothing can connect until AI assistants can
log in, which comes next.
