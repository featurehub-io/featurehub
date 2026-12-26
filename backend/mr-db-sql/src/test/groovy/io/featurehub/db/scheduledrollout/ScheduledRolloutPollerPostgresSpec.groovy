package io.featurehub.db.scheduledrollout

import spock.lang.Requires

/** the same, on PostgreSQL */
@Requires({ PostgresDatabase.available })
class ScheduledRolloutPollerPostgresSpec extends ScheduledRolloutPollerSpec {
  static {
    PostgresDatabase.start()
  }
}
