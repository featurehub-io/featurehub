---
type: feature
---
AI assistants that support MCP (such as Claude, ChatGPT, Cursor and VS Code) can now connect to FeatureHub at
`<your FeatureHub address>/mcp`. They work as the person who connects them, with no more than that person's permissions,
read only unless the person allows changes, and never changing a value in an environment whose policy doesn't let AI
assistants make changes, as a production one doesn't at first (a new feature still gets its starting value in every
environment). A feature
marked secret gets no special handling: an assistant can read its value. Nobody can connect until a superuser allows it in System Configuration (`mcp.access`). A
superuser can also allow only chosen assistants (`mcp.client-policy` and `mcp.allowed-clients`), and decide whether desktop and editor assistants may connect
alongside them (`mcp.allow-local-assistants`). See "Connecting AI Assistants". Feature history over several environments or features is now ordered by when each change was made.
