package io.featurehub.db.services

import io.ebean.Database
import io.ebean.DatabaseFactory
import io.ebean.config.DatabaseConfig
import io.ebean.datasource.DataSourceConfig
import io.featurehub.db.model.DbPerson
import spock.lang.Specification

import java.time.LocalDateTime

/** Whether anybody has been added yet, in a database of its own: the other specs' has always had people in it. */
class FirstPersonSpec extends Specification {
  Database database
  PersonSqlApi personSqlApi

  def setup() {
    def config = new DatabaseConfig()
    config.name = "first_person"
    config.defaultServer = false
    config.register = false
    config.dataSourceConfig = new DataSourceConfig().url("jdbc:h2:mem:first_person;DB_CLOSE_DELAY=0").username("sa").password("").driver("org.h2.Driver")
    config.ddlGenerate = true
    config.ddlRun = true
    database = DatabaseFactory.create(config)
    personSqlApi = new PersonSqlApi(database, Mock(Conversions), Mock(ArchiveStrategy), Mock(InternalGroupSqlApi))
  }

  def cleanup() {
    database?.shutdown()
  }

  def "nobody has been added until someone other than the person the migrations add is"() {
    expect:
      personSqlApi.noUsersExist()
    when: "the database's migrations have run"
      def migrator = new DbPerson.Builder().email("migrator@internal.featurehub.io").name("Migrator").build()
      migrator.id = new UUID(0, 0)
      migrator.whenArchived = LocalDateTime.now()
      database.save(migrator)
    then:
      personSqlApi.noUsersExist()
    when:
      database.save(new DbPerson.Builder().email("orm@omuandco.example").name("Ormkorn").build())
    then:
      !personSqlApi.noUsersExist()
  }
}
