package io.featurehub.db.services

import io.ebean.DB
import io.ebean.Database
import io.ebean.PersistenceContextScope
import io.ebean.Transaction
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.DbServiceAccount
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.FeatureValueType
import spock.lang.Specification

import java.time.LocalDateTime

/** Archiving something archives what is in it, but what was archived before keeps its name and when that was. */
class ArchiveStrategySpec extends Specification {
  static final String EARLIER = Conversions.archiveSuffix + "earlier"

  Database db = DB.getDefault()
  CacheSource cacheSource = Mock()
  DbArchiveStrategy archiveStrategy = new DbArchiveStrategy(cacheSource)
  LocalDateTime before = LocalDateTime.now().minusDays(3).withNano(0)
  DbPerson ling
  DbOrganization org
  DbPortfolio portfolio
  Transaction transaction

  def setup() {
    // the other specs share the database, and expect it to have only one organisation
    transaction = db.beginTransaction()
    ling = new DbPerson.Builder().email("ling-${UUID.randomUUID()}@kwong.com").name("ling").build()
    ling.save()
    org = new DbOrganization.Builder().name("omu&co").build()
    org.save()
    portfolio = portfolio("kwong pastry")
  }

  def cleanup() { transaction.end() }

  DbPortfolio portfolio(String name) {
    return saved(new DbPortfolio.Builder().name(name).description("p").organization(org).whoCreated(ling).build())
  }

  DbApplication app(String name) {
    return saved(new DbApplication.Builder().name(name).description("a").portfolio(portfolio).whoCreated(ling).build())
  }

  DbEnvironment env(DbApplication app, String name) {
    return saved(new DbEnvironment.Builder().name(name).description("e").parentApplication(app).whoCreated(ling).build())
  }

  DbApplicationFeature feature(DbApplication app, String key) {
    return saved(new DbApplicationFeature.Builder().key(key).name("tofu").parentApplication(app).valueType(FeatureValueType.STRING).build())
  }

  DbGroup group(String name) {
    return saved(new DbGroup.Builder().name(name).owningPortfolio(portfolio).owningOrganization(org).whoCreated(ling).build())
  }

  DbServiceAccount serviceAccount(String name) {
    return saved(new DbServiceAccount(ling, ling, name, "s", UUID.randomUUID().toString(), UUID.randomUUID().toString(), portfolio))
  }

  static <T> T saved(T thing) {
    thing.save()
    return thing
  }

  /** as it was left by being archived three days ago */
  def <T> T earlier(T thing) {
    thing.whenArchived = before
    if (thing instanceof DbApplicationFeature) thing.key += EARLIER
    else if (!(thing instanceof DbApplication)) thing.name += EARLIER
    return saved(thing)
  }

  /** read again, not what the transaction has already */
  def now(Object thing) {
    db.find(thing.class).setPersistenceContextScope(PersistenceContextScope.QUERY).where().idEq(thing.id).findOne()
  }

  static String called(Object thing) { thing instanceof DbApplicationFeature ? thing.key : thing.name }

  def "archiving a portfolio leaves alone what was archived in it before"() {
    given:
      def live = app("chago")
      def gone = earlier(app("juad"))
      def alive = [portfolio, live, env(live, "isaan"), feature(live, "fiona"), group("fwend"), serviceAccount("uni")]
      def archived = [gone, earlier(env(live, "khon kaen")), earlier(feature(live, "tofu")), earlier(group("always wonder")),
                      earlier(serviceAccount("char-siu")), earlier(env(gone, "isaan")), earlier(feature(gone, "tofu"))]
      def names = archived.collect { called(it) }
    when:
      archiveStrategy.archivePortfolio(now(portfolio))
    then:
      alive.every { now(it).whenArchived?.isAfter(before) }
      archived.every { now(it).whenArchived == before }
      archived.collect { called(now(it)) } == names
    and: "only what was live is taken out of the caches"
      1 * cacheSource.deleteEnvironment(alive[2].id)
      1 * cacheSource.deleteServiceAccount(alive[5].id)
      1 * cacheSource.publishFeatureChange({ it.id == alive[3].id }, _, "fiona")
      0 * cacheSource._
  }

  def "something still live in an application that was archived before is archived"() {
    given:
      def gone = earlier(app("juad"))
      def env = env(gone, "isaan")
    when:
      archiveStrategy.archivePortfolio(now(portfolio))
    then:
      now(gone).whenArchived == before
      now(env).whenArchived
      1 * cacheSource.deleteEnvironment(env.id)
  }

  def "archiving an organisation leaves alone a portfolio that was archived before"() {
    given:
      def gone = earlier(portfolio("keep silent"))
    when:
      archiveStrategy.archiveOrganization(now(org))
    then:
      now(portfolio).whenArchived
      now(gone).whenArchived == before
      now(gone).name == "keep silent" + EARLIER
  }

  def "archiving an organisation that was archived before keeps when that was, and archives what is still live in it"() {
    given: "organisations aren't renamed when archived, so only the date marks it"
      org.whenArchived = before
      org.save()
    when:
      archiveStrategy.archiveOrganization(now(org))
    then:
      now(org).whenArchived == before
      now(org).name == "omu&co"
      now(portfolio).whenArchived?.isAfter(before)
  }
}
