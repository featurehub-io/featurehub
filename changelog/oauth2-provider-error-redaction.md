---
type: bugfix
---
When an OAuth2 provider refuses a sign-in and its error text repeats the client secret, the sign-in code or a token,
FeatureHub now writes `[redacted]` in its place in the server log. The check of the OAuth2 URLs when FeatureHub starts
now refuses a port that isn't between 1 and 65535, and accepts an IPv6 address that names its network interface, such as
`http://[fe80::1%eth0]:8080/token`.
