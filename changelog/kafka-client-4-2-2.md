---
type: security
---
FeatureHub's own Kafka client library is now 4.2.2, which has the fixes for CVE-2026-111115 and CVE-2026-111108. It needs
your brokers to be on Kafka 2.1 or later. Both CVEs let someone crash a Kafka broker, and upgrading FeatureHub doesn't fix
your brokers: upgrade those separately, to Kafka 4.2.2, 4.3.2 or 4.4.0.
