---
type: feature
---
Setting feature values and retiring them can now be given separately, to groups and to service accounts: "Change value / Retire" on the permission pages is now "Set value" and "Retire", which are the new roles `SET_VALUE` and `RETIRE` in the API. `CHANGE_VALUE` still allows both, so nobody's permissions change. Before using the new roles, upgrade every server (including `edge-rest`) and refresh any open Admin UI page. If you use the Management API directly, an update that leaves `retired` out now keeps it as it is, where before it un-retired the value, so send `false` to un-retire. `retired` is now nullable in the API definition, though responses always have it, and a client that rejects role names it doesn't know needs regenerating.
