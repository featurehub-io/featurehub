---
type: bugfix
---
Email addresses are now always stored in lower case. Before, an admin who changed someone's address, or the first
superuser at setup, could save it in capitals. On upgrade, stored addresses in capitals are lower-cased. Where two
people's addresses differ only in their capitals, both are left as they are and the Management Repository logs them on
every start, so an admin can change one. SCIM now finds people by an exact match on the lower case address.
