---
type: feature
---
AI assistants that support MCP (such as Claude, ChatGPT, Cursor and VS Code) can now connect to FeatureHub at
`<your FeatureHub address>/mcp`. They work as the person who connects them, with no more than that person's permissions,
read only unless the person allows changes, and never in production environments unless a superuser allows it. Nobody
can connect until a superuser sets `mcp.access` in System Configuration. A superuser can also allow only chosen
assistants (`mcp.client-policy` and `mcp.allowed-clients`), and decide whether desktop and editor assistants may connect
alongside them (`mcp.allow-local-assistants`). See "Connecting AI Assistants".
