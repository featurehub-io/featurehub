package io.featurehub.app.db.utils

import spock.lang.Specification

/**
 * The read replica can be configured with environment variables (DB_REPLICA_URL), as the main database can (DB_URL):
 * an environment variable cannot contain the - in db-replica.
 */
class DatasourcePropertiesSpec extends Specification {
  def env = [
    "DB_URL": "jdbc:postgresql://kwong:5432/featurehub",
    "DB_USERNAME": "ling",
    "DB_REPLICA_URL": "jdbc:postgresql://orm:5432/featurehub",
    "DB_REPLICA_USERNAME": "kornaphat",
    "PATH": "/usr/bin"
  ]

  def "the replica's settings come from DB_REPLICA_ environment variables"() {
    when:
      def p = CommonDbFeature.datasourceProperties("db-replica", [:], env)
    then:
      p == ["datasource.db-replica.url": "jdbc:postgresql://orm:5432/featurehub",
            "datasource.db-replica.username": "kornaphat"] as Properties
  }

  def "the main database does not take the replica's environment variables"() {
    when:
      def p = CommonDbFeature.datasourceProperties("db", [:], env)
    then:
      p == ["datasource.db.url": "jdbc:postgresql://kwong:5432/featurehub",
            "datasource.db.username": "ling"] as Properties
  }

  def "system properties are used for both"() {
    given:
      def props = ["db.url": "jdbc:h2:mem:ling", "db-replica.url": "jdbc:h2:mem:orm", "user.home": "/home/chago"]
    expect:
      CommonDbFeature.datasourceProperties("db", props, [:]) == ["datasource.db.url": "jdbc:h2:mem:ling"] as Properties
      CommonDbFeature.datasourceProperties("db-replica", props, [:]) ==
        ["datasource.db-replica.url": "jdbc:h2:mem:orm"] as Properties
  }

  def "environment variables named like the properties are used where the platform allows them"() {
    expect:
      CommonDbFeature.datasourceProperties("db-replica", [:], ["db-replica.url": "jdbc:h2:mem:fiona"]) ==
        ["datasource.db-replica.url": "jdbc:h2:mem:fiona"] as Properties
  }
}
