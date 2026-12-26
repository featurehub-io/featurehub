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

  /**
   * the columns [sql] declares, adds, changes or renames to: each name followed by one of Oracle's types, at the start
   * of a line, after a ( or a , (several can share a line), or after an alter table's add or modify
   */
  static List<String> columnsIn(String sql) {
    def type = '(?:n?varchar2?|n?char|n?clob|blob|number|timestamp|date|raw|long|integer|int|smallint|decimal|' +
      'float|real|binary_float|binary_double|boolean|interval|xmltype|json|rowid|urowid|bfile)'
    def column = ~/(?im)(?:^|[(,]|\b(?:add|modify)\s+(?:column\s+)?)\s*\(?\s*([a-z0-9_]+)\s+${type}\b/
    def renamed = ~/(?i)rename\s+column\s+\w+\s+to\s+(\w+)/
    return (sql =~ column).collect { it[1] } + (sql =~ renamed).collect { it[1] }
  }

  def "every column is found, whatever its Oracle type and however many share a line"() {
    expect:
      columnsIn(sql) as Set == expected as Set
    where:
      sql                                                                          | expected
      "create table fh_ling (\n  code_challenge varchar2(128) not null, resource varchar2(2000)\n);" | ['code_challenge', 'resource']
      "create table fh_orm (\n  resource nvarchar2(1000),\n  kwong nchar(1),\n  juad nclob\n);"   | ['resource', 'kwong', 'juad']
      "create table fh_uni (\n  tofu binary_double,\n  chago binary_float not null,\n  fiona long\n);" | ['tofu', 'chago', 'fiona']
      "alter table fh_ling add (uni number(10,2), size varchar2(10));"            | ['uni', 'size']
      "alter table fh_ling modify fwend timestamp;"                                 | ['fwend']
      "alter table fh_ling rename column ormkorn to omu;"                           | ['omu']
      "alter table fh_ling add constraint ck_fh_ling_kind check ( kind in ('A','B'));" | []
  }

  def "no column in the Oracle migrations is called a word Oracle reserves"() {
    given:
      def folder = new File("../mr-db-ebean/src/main/resources/dbmigration/oracle")
    when:
      def columns = folder.listFiles().findAll { it.name.endsWith('.sql') }.collectMany { file ->
        columnsIn(file.text).collect { [file.name, it] }
      }
    then:
      columns.contains(['1.49__mcp.sql', 'code_challenge']) // create table, varchar2
      columns.contains(['1.16.sql', 'u_env_inf']) // alter table, varchar
      columns.findAll { it[1].toLowerCase() in ORACLE_RESERVED } == []
  }
}
