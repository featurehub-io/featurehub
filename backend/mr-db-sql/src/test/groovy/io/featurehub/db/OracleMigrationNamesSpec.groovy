package io.featurehub.db

import spock.lang.Specification

/**
 * The specs run on H2, so this checks what they can't of the Oracle migrations.
 *
 * Oracle before 12.2 refuses a name longer than 30 characters. Ebean shortens the names it makes up, but not one given
 * in an @Index or @UniqueConstraint, so this checks every name the Oracle migrations create.
 */
class OracleMigrationNamesSpec extends Specification {
  static final int ORACLE_NAME_LIMIT = 30
  // select keyword from v$reserved_words where reserved = 'Y'
  static final Set<String> ORACLE_RESERVED = ('all alter and any as asc between by char check cluster compress connect ' +
    'create date decimal default delete desc distinct drop else except exclusive exists float for from grant group ' +
    'having identified in index insert integer intersect into is like lock long minus mode nocompress not nowait null ' +
    'number of on option or order pctfree prior public raw rename resource revoke select set share size smallint start ' +
    'synonym table then to trigger union unique update values varchar varchar2 view where with').split(' ') as Set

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

  def "no column in the Oracle migrations is called a word Oracle reserves"() {
    given:
      def folder = new File("../mr-db-ebean/src/main/resources/dbmigration/oracle")
      def type = '(?:varchar2|number|clob|blob|timestamp|date|raw|char|integer|float)'
      def column = ~/(?im)^\s*(?:alter\s+table\s+\w+\s+(?:add|modify)\s+(?:column\s+)?\(?\s*)?([a-z0-9_]+)\s+${type}\b/
      def renamed = ~/(?i)rename\s+column\s+\w+\s+to\s+(\w+)/
    when:
      def columns = folder.listFiles().findAll { it.name.endsWith('.sql') }.collectMany { file ->
        ((file.text =~ column).collect { it[1] } + (file.text =~ renamed).collect { it[1] }).collect { [file.name, it] }
      }
    then:
      columns.contains(['1.49__mcp.sql', 'code_challenge'])
      columns.findAll { it[1].toLowerCase() in ORACLE_RESERVED } == []
  }
}
