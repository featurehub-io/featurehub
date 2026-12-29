package io.featurehub.db.scheduledrollout

import spock.lang.Requires

/** the same, on PostgreSQL */
@Requires({ PostgresDatabase.available })
class ScheduledRolloutManagePostgresSpec extends ScheduledRolloutManageSpec {
  static {
    PostgresDatabase.start()
  }
}
