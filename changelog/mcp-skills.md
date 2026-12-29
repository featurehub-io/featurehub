---
type: feature
---
AI agents connected through MCP can now set the value a strategy serves for a feature in one environment, with
the new `set_strategy_value` tool. It works only for strategies the value already has (its own, and the application
and portfolio strategies linked to it) and changes nothing else: not the strategies themselves, their order, the
value's default, lock or retired flag. As with any other change, the person needs permission to change values there,
locked values can't be changed, and the environment's policy must let AI agents make changes.

This is the first MCP *skill*: a group of tools a superuser can switch off for the whole organisation in System
Configuration (*AI agents (MCP)*, *Skills*, or the `mcp.skills.strategy-values` setting). Skills are on by
default, and switching one off also applies to agents already connected.

Strategies returned by the MCP tools now include their ids, so an agent can choose one by id.
