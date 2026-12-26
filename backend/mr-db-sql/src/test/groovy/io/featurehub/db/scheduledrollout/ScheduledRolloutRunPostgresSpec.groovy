package io.featurehub.db.scheduledrollout

import spock.lang.Requires

/** the same, on PostgreSQL */
@Requires({ PostgresDatabase.available })
class ScheduledRolloutRunPostgresSpec extends ScheduledRolloutRunSpec {
  static {
    PostgresDatabase.start()
  }
}
