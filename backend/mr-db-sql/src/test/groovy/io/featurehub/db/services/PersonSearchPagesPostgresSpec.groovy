package io.featurehub.db.services

import io.featurehub.db.scheduledrollout.PostgresDatabase
import spock.lang.Requires

/** the same, on PostgreSQL */
@Requires({ PostgresDatabase.available })
class PersonSearchPagesPostgresSpec extends PersonSearchPagesSpec {
  static {
    PostgresDatabase.start()
  }
}
