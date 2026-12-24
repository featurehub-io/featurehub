---
type: security
---
With only chosen AI assistants allowed (`mcp.client-policy` set to `ALLOWLIST`), an assistant that receives access
through an app's link (such as `cursor://`) can now only connect when a superuser has listed that link's scheme in the
new `mcp.trusted-app-schemes` setting (System Configuration, *AI assistants (MCP)*, *Trusted app links*). Some app links
are opened by a web browser and pass access on to a website, and FeatureHub can't tell which, so only the apps you list
are trusted. `mcp.allow-local-assistants` now covers only assistants that receive access at `localhost` or a loopback
address: if you allowed local assistants and use one such as Cursor, add its scheme (for example `cursor`) to keep it
connected.
