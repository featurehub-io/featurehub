---
type: none
---
Groundwork for connecting AI assistants through MCP: database migration 1.49 adds the tables for MCP connections,
the groups allowed to connect, authorization codes, pending authorization requests and signing keys, and System Config
gains the `mcp.*` settings (nobody may connect until `mcp.access` is set). Nothing can connect until the MCP endpoint
is added.
