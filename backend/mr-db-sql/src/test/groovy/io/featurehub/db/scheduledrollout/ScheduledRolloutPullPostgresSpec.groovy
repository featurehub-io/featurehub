package io.featurehub.db.scheduledrollout

import spock.lang.Requires

/** the same, on PostgreSQL */
@Requires({ PostgresDatabase.available })
class ScheduledRolloutPullPostgresSpec extends ScheduledRolloutPullSpec {
  static {
    PostgresDatabase.start()
  }
}
