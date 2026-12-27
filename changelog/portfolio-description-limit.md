---
type: bugfix
---
The API now refuses a portfolio description longer than 255 characters, with a 400. It said it accepted up to 400, but
the database holds 255, so a longer one failed to save.
