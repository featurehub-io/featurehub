---
type: breaking
---
Passwords set at first-run setup, registration, an administrator's password reset or a password change must meet a complexity policy: by default 8 to 40 characters with an uppercase letter, a lowercase letter and a digit. Existing passwords keep working. Scripts that set weaker passwords through the API will get a `400`; the `auth.password.*` settings change or relax the policy (see the identity documentation).
