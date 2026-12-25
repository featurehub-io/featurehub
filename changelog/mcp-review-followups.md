---
type: bugfix
---
Connecting an AI assistant with a password no longer checks the password twice. The second check, which catches a
password reset while someone is signing in, now compares the stored password with the one that matched, so the
password is hashed once and the sign-in is recorded once.

When every host lookup or metadata fetch for AI assistants is in use, the assistant's site is no longer treated as
unreachable for a minute: it can connect again as soon as the server is less busy.
