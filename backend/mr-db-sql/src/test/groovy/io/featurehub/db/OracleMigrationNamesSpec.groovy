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
  // the words in v$reserved_words that Oracle 23 refuses as the name of a column
  static final Set<String> ORACLE_RESERVED = ('access add all alter and any as asc audit between by char check cluster column comment compress ' +
    'connect create current date decimal default delete desc distinct drop else except exclusive ' +
    'exists file float for from grant group having identified immediate in increment index initial ' +
    'insert integer intersect into is level like lock long maxextents minus mlslabel mode modify ' +
    'noaudit nocompress not nowait null number of offline on online option or order pctfree prior ' +
    'public raw rename resource revoke row rowid rownum rows select session set share size smallint ' +
    'start successful synonym sysdate table then to trigger uid union unique update user validate ' +
    'values varchar varchar2 view whenever where with').split(' ') as Set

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
      def type = '(?:varchar2?|number|clob|blob|timestamp|date|raw|char|integer|float)'
      def column = ~/(?im)^\s*(?:alter\s+table\s+\w+\s+(?:add|modify)\s+(?:column\s+)?\(?\s*)?([a-z0-9_]+)\s+${type}\b/
      def renamed = ~/(?i)rename\s+column\s+\w+\s+to\s+(\w+)/
    when:
      def columns = folder.listFiles().findAll { it.name.endsWith('.sql') }.collectMany { file ->
        ((file.text =~ column).collect { it[1] } + (file.text =~ renamed).collect { it[1] }).collect { [file.name, it] }
      }
    then:
      columns.contains(['1.49__mcp.sql', 'code_challenge']) // create table, varchar2
      columns.contains(['1.16.sql', 'u_env_inf']) // alter table, varchar
      columns.findAll { it[1].toLowerCase() in ORACLE_RESERVED } == []
  }
}
