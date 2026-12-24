---
type: improvement
---
Groundwork for connecting AI assistants through MCP: the `/mcp` endpoint and its tools (reading portfolios,
applications, environments and features; changing feature values, creating features and renaming them), and
`/.well-known/oauth-protected-resource`. `/mcp`, `/mcp/*` and `/.well-known/*` are now routed to the server, so a
`jersey.prefixes` setting that overrides the defaults needs them added. A browser may only call `/mcp` from the
server's own origin, or, with `mcp.allowed-origins` set (comma separated, such as `https://featurehub.example.com`), from
one of those, which also refuses DNS rebinding pages. Nothing can connect until AI assistants can log in, which comes
next. A feature marked secret gets no special handling: FeatureHub has no process for secrets, so its values are read
and changed like any other feature's.
