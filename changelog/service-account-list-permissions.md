---
type: security
---
Listing a portfolio's service accounts is now refused (403) to people who are neither in one of its groups nor a superuser. The SDK URLs in these lists are now only given for environments where the person's own roles cover the service account's; before, a member with no roles was given all of them. API clients that list service accounts as someone with few or no roles may see fewer SDK URLs.
