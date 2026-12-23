package io.featurehub.db

import spock.lang.Specification

/**
 * Oracle before 12.2 refuses a name longer than 30 characters. Ebean shortens the names it makes up, but not one given
 * in an @Index or @UniqueConstraint, so this checks every name the Oracle migrations create.
 */
class OracleMigrationNamesSpec extends Specification {
  static final int ORACLE_NAME_LIMIT = 30

  def "every table, index and constraint name in the Oracle migrations fits Oracle's limit"() {
    given:
      def folder = new File("../mr-db-ebean/src/main/resources/dbmigration/oracle")
      def named = ~/(?i)(?:create\s+(?:unique\s+)?index|constraint|create\s+table)\s+([a-z0-9_]+)/
    when:
      def tooLong = folder.listFiles().findAll { it.name.endsWith('.sql') }.collectMany { file ->
        (file.text =~ named).collect { it[1] }.findAll { it.length() > ORACLE_NAME_LIMIT }.collect { "${file.name}: $it" }
      }
    then:
      folder.listFiles().any { it.name.endsWith('.sql') }
      tooLong == []
  }
}
