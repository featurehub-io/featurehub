---
type: none
---
A backend test no longer fails now and then in a parallel build: it calls Jersey directly instead of starting a server
on a port another test could take.
