---
type: feature
---
Every feature now has a value in every environment of its application, whatever its type. A new string, number or JSON
feature starts in each environment with no value set and unlocked (a boolean starts `false` and locked, as before),
each with a history entry and a feature `CREATE` webhook. A new environment gets a value for every feature, and a
restored feature gets one in any environment added while it was archived.

On upgrade, a one-off job gives each feature a value, with no value set and unlocked, in every environment where it
has none, which is what SDKs were already being sent for it. Each value gets a history entry but no webhook, and each
environment changed is sent to Edge once, unless it is no longer published. It runs as the Management Repository
starts, and again on each later start for any environment still missing a value (one that couldn't be done, or one a
server of an older version left out during an upgrade).

Setting a feature's first value works as before: a request with no version (or version 0) changes the value the
feature started with, as long as no one has changed it since (renaming the feature, changing its type or changing a
feature group it is in doesn't count). Otherwise it is refused as a conflict: read the value and send its version. It
needs the same permissions as any other change to the value. If a value was still missing, one is made as the feature
starts, with a feature `CREATE` webhook, and the change follows as an `UPDATE`.

A new environment is now sent to Edge once, with all of its values, instead of a message for each feature. When values
are saved across several environments at once and one is refused, those already saved are now sent to Edge as well.

The Admin UI no longer shows a made-up value for a feature with no value in an environment: if one is still missing
(for example one left out by a server of an older version during an upgrade), the cell shows it as not set. It stays
that way until the Management Repository next starts and gives it a value, or something sets it: a request to the API,
a test SDK, or a feature group the feature is in.
