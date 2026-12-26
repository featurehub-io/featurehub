---
type: none
---
The Admin UI browser tests unlock a new feature's value in the production environment before changing it (since
environment labels, a value there starts locked), and the SCIM test reads a copied token the same way the other
tests do when the Admin UI is served over plain http.
