---
type: feature
---
Superusers can now choose each kind of change AI assistants connected through MCP may make: setting feature values,
setting the value a strategy serves, retiring features, creating features, and editing feature names and descriptions.
Each is on by default, has its own checkbox in System Configuration under *AI assistants (MCP)*, *What assistants can
do*, and can be switched off with all the others at once. Looking things up is always on. Changes also apply to
assistants already connected.

Retiring a feature, or bringing it back, is now a tool of its own (`retire_feature`), so `set_feature_value` only sets
the value.

The settings page is laid out again: it shows only who may connect until someone may, takes lengths of time as a number
of minutes, hours or days, and saves the chosen groups with everything else.
