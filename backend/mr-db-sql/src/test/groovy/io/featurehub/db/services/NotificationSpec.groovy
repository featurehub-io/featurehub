package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbNotification
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPersonalAccessToken
import io.featurehub.db.model.query.QDbJobLease
import io.featurehub.db.model.query.QDbNotification
import io.featurehub.db.model.query.QDbNotificationRead
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.NotificationAudience
import io.featurehub.mr.model.NotificationSeverity
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.Portfolio

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import spock.lang.Unroll

/**
 * Notifications about tokens about to expire: who they are addressed to, who sees them, and that writing them again
 * changes nothing.
 */
class NotificationSpec extends Base2Spec {
  NotificationSqlApi api
  PersonalAccessTokenSqlApi tokens
  PortfolioSqlApi portfolioSqlApi
  Instant now

  def setup() {
    now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
    api = new NotificationSqlApi(convertUtils)
    api.clock = Clock.fixed(now, ZoneOffset.UTC)
    tokens = new PersonalAccessTokenSqlApi(convertUtils)
    tokens.clock = Clock.fixed(now, ZoneOffset.UTC)
    portfolioSqlApi = new PortfolioSqlApi(db, convertUtils, archiveStrategy)
    // each notification is written in a transaction of its own, which only sees what the test has committed
    commit()
  }

  void commit() {
    db.currentTransaction()?.commitAndContinue()
  }

  DbPerson person(String name, PersonType type = PersonType.PERSON) {
    def p = new DbPerson.Builder().name(name).email("${ranName()}@kwong.example".toString()).personType(type).build()
    db.save(p)
    return p
  }

  DbPersonalAccessToken token(DbPerson owner, Duration expiresIn, String name = 'kwong pastry') {
    def t = new DbPersonalAccessToken()
    t.person = owner
    t.organization = findOrganization()
    t.name = name
    t.tokenHash = UUID.randomUUID().toString().replace('-', '') + UUID.randomUUID().toString().replace('-', '')
    t.tokenHint = 'fhp_ling'
    t.scopes = 'read'
    t.whenExpires = now.plus(expiresIn)
    db.save(t)
    return t
  }

  Portfolio portfolio() {
    return portfolioSqlApi.createPortfolio(new CreatePortfolio().name(ranName()).description('isaan'), Opts.empty(), superuser)
  }

  /** a person in the portfolio's admin group */
  DbPerson portfolioAdmin(Portfolio p, String name) {
    def admin = person(name)
    def group = groupSqlApi.getPortfolioAdminGroup(p.id) ?:
      groupSqlApi.createGroup(p.id, new CreateGroup().name(ranName()).admin(true), superPerson).id
    groupSqlApi.systemAddPersonsToGroup(group, [admin.id], Opts.empty())
    return admin
  }

  void inGroupOf(Portfolio p, DbPerson member) {
    def group = groupSqlApi.createGroup(p.id, new CreateGroup().name(ranName()), superPerson)
    groupSqlApi.systemAddPersonsToGroup(group.id, [member.id], Opts.empty())
  }

  @CompileStatic
  static List<DbNotification> about(UUID tokenId) {
    return new QDbNotification().subjectId.eq(tokenId).orderBy().dedupeKey.asc().findList()
  }

  @CompileStatic
  static List<DbNotification> openAbout(UUID tokenId) {
    return new QDbNotification().subjectId.eq(tokenId).whenResolved.isNull().findList()
  }

  @CompileStatic
  static void deleteNotificationsAbout(UUID tokenId) {
    new QDbNotification().subjectId.eq(tokenId).delete()
  }

  @CompileStatic
  static int readRowsOf(UUID personId) {
    return new QDbNotificationRead().id.personId.eq(personId).findCount()
  }

  @CompileStatic
  static void deleteLease(String name) {
    new QDbJobLease().jobName.eq(name).delete()
  }

  def "a person's token expiring within 30 days is a notification to them, and within 7 days a warning that replaces it"() {
    given:
      def ling = person('Ling Kwong')
      def t = token(ling, Duration.ofDays(20))
      commit()
    when:
      api.produceTokenExpiryNotifications(now)
    then:
      def first = about(t.id)
      first.size() == 1
      first[0].audience == 'PERSON'
      first[0].person.id == ling.id
      first[0].code == 'token.expiring'
      first[0].severity == 'INFO'
      first[0].params.tokenName == 'kwong pastry'
      first[0].params.tokenHint == 'fhp_ling'
      first[0].params.ownerType == 'PERSON'
      first[0].params.thresholdDays == '30'
      api.list(ling.id)*.subjectId == [t.id]
    when: "two weeks later"
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(14)))
    then:
      def open = openAbout(t.id)
      open.size() == 1
      open[0].severity == 'WARNING'
      open[0].params.thresholdDays == '7'
  }

  def "running it again, or on another server at the same time, writes nothing new"() {
    given:
      def orm = person('Orm Kornaphat')
      def t = token(orm, Duration.ofDays(5))
      commit()
    when:
      def first = api.produceTokenExpiryNotifications(now)
      def second = api.produceTokenExpiryNotifications(now)
      def other = new NotificationSqlApi(convertUtils)
      def third = other.produceTokenExpiryNotifications(now)
    then:
      first >= 1
      second == 0
      third == 0
      about(t.id).size() == 1
  }

  def "a notification already written doesn't stop the next one being written"() {
    given: "two tokens, and the first one's notification already there"
      def ling = person('Lingling')
      def t1 = token(ling, Duration.ofDays(3), 'uni')
      def t2 = token(ling, Duration.ofDays(4), 'tofu')
      commit()
      api.produceTokenExpiryNotifications(now)
      deleteNotificationsAbout(t2.id)
      commit()
    when:
      api.produceTokenExpiryNotifications(now)
    then:
      about(t1.id).size() == 1
      about(t2.id).size() == 1
  }

  def "a token far from expiring, revoked, or of an archived person gets no notification"() {
    given:
      def ling = person('Kwong')
      def far = token(ling, Duration.ofDays(60), 'far')
      def revoked = token(ling, Duration.ofDays(3), 'revoked')
      revoked.whenRevoked = now
      db.save(revoked)
      def archived = person('Sirilak')
      archived.whenArchived = java.time.LocalDateTime.now()
      db.save(archived)
      def archivedToken = token(archived, Duration.ofDays(3), 'archived')
      commit()
    when:
      api.produceTokenExpiryNotifications(now)
    then:
      about(far.id).isEmpty()
      about(revoked.id).isEmpty()
      about(archivedToken.id).isEmpty()
  }

  def "revoking a token resolves its notifications, and so does revoking all of a person's"() {
    given:
      def chago = person('Chago')
      def t1 = token(chago, Duration.ofDays(3), 'chago one')
      def t2 = token(chago, Duration.ofDays(3), 'chago two')
      commit()
      api.produceTokenExpiryNotifications(now)
    when:
      tokens.revoke(chago.id, t1.id, chago.id)
    then:
      openAbout(t1.id).isEmpty()
      openAbout(t2.id).size() == 1
    when:
      tokens.revokeAll(chago.id, chago.id)
    then:
      openAbout(t2.id).isEmpty()
      api.list(chago.id).isEmpty()
  }

  def "revoking all of a person's tokens leaves the notifications about their tokens of another organisation open"() {
    given:
      def chago = person('Chago')
      def here = token(chago, Duration.ofDays(3), 'omu&co')
      // this organisation's id, read while it is the only one, as ConvertUtils looks for exactly one
      def thisOrganisation = convertUtils.organizationId()
      def elsewhere = token(chago, Duration.ofDays(3), 'kwong pastry')
      elsewhere.organization = otherOrganisation()
      db.save(elsewhere)
      commit()
      api.produceTokenExpiryNotifications(now)
    and:
      def tokensHere = new PersonalAccessTokenSqlApi(Stub(Conversions) { organizationId() >> thisOrganisation })
      tokensHere.clock = Clock.fixed(now, ZoneOffset.UTC)
    when:
      tokensHere.revokeAll(chago.id, chago.id)
    then:
      openAbout(here.id).isEmpty()
      openAbout(elsewhere.id).size() == 1
    cleanup: "open source has one organisation, which the other tests rely on"
      removeOrganisationOf(elsewhere)
      commit()
  }

  @CompileStatic
  static void removeOrganisationOf(DbPersonalAccessToken token) {
    def orgId = token.organization.id
    new QDbNotification().subjectId.eq(token.id).delete()
    new QDbPersonalAccessToken().id.eq(token.id).delete()
    new QDbOrganization().id.eq(orgId).delete()
  }

  @CompileStatic
  static DbOrganization otherOrganisation() {
    def other = new DbOrganization.Builder().name('always wonder').build()
    other.save()
    return other
  }

  def "archiving a person resolves the notifications about their tokens"() {
    given:
      def fiona = person('Fiona')
      def t = token(fiona, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
    when:
      archiveStrategy.archivePerson(fiona)
    then:
      openAbout(t.id).isEmpty()
  }

  def "an expired token gets a final notification, and the expiring one is resolved"() {
    given:
      def juad = person('Juad')
      def t = token(juad, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
    when: "after it has expired"
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(4)))
    then:
      def open = openAbout(t.id)
      open.size() == 1
      open[0].code == 'token.expired'
      open[0].severity == 'WARNING'
  }

  def "an admin service account's token is a notification to the superadmins, and its portfolio's admins when it is in one portfolio only"() {
    given:
      def p = portfolio()
      def admin = portfolioAdmin(p, 'Ormkorn')
      def sa = person('Always Wonder', PersonType.SERVICEACCOUNT)
      inGroupOf(p, sa)
      def t = token(sa, Duration.ofDays(3))
      commit()
    when:
      api.produceTokenExpiryNotifications(now)
    then:
      about(t.id)*.audience.toSet() == ['SUPERADMIN', 'PORTFOLIO_ADMIN'].toSet()
      about(t.id).find { it.audience == 'PORTFOLIO_ADMIN' }.portfolio.id == p.id
    and: "the portfolio's admin sees it, and so does a superadmin, once each"
      api.list(admin.id).collect { it.audience } == [NotificationAudience.PORTFOLIO_ADMIN]
      api.list(superuser).findAll { it.subjectId == t.id }*.audience == [NotificationAudience.SUPERADMIN]
    and: "the account itself and an unrelated person see nothing"
      api.list(sa.id).isEmpty()
      api.list(person('Keep Silent').id).isEmpty()
  }

  def "an admin service account in two portfolios is a notification to the superadmins only"() {
    given:
      def p1 = portfolio()
      def p2 = portfolio()
      def admin = portfolioAdmin(p1, 'Kornaphat')
      def sa = person('Omu and co', PersonType.SERVICEACCOUNT)
      inGroupOf(p1, sa)
      inGroupOf(p2, sa)
      def t = token(sa, Duration.ofDays(3))
      commit()
    when:
      api.produceTokenExpiryNotifications(now)
    then:
      about(t.id)*.audience == ['SUPERADMIN']
      api.list(admin.id).isEmpty()
  }

  def "a portfolio admin sees the notifications of every portfolio they administer, however many there are"() {
    given: "IN lists of one portfolio, so two portfolios need two of them"
      api.portfolioBatch = 1
      def p1 = portfolio()
      def p2 = portfolio()
      def admin = portfolioAdmin(p1, 'Lingling')
      def group2 = groupSqlApi.getPortfolioAdminGroup(p2.id) ?:
        groupSqlApi.createGroup(p2.id, new CreateGroup().name(ranName()).admin(true), superPerson).id
      groupSqlApi.systemAddPersonsToGroup(group2, [admin.id], Opts.empty())
      def sa1 = person('Isaan bot', PersonType.SERVICEACCOUNT)
      def sa2 = person('Khon Kaen bot', PersonType.SERVICEACCOUNT)
      inGroupOf(p1, sa1)
      inGroupOf(p2, sa2)
      def t1 = token(sa1, Duration.ofDays(3))
      def t2 = token(sa2, Duration.ofDays(3))
      commit()
    when:
      api.produceTokenExpiryNotifications(now)
    then:
      api.list(admin.id)*.subjectId.toSet() == [t1.id, t2.id].toSet()
      api.unreadCount(admin.id) == 2
  }

  def "the earlier notice stays open for a recipient whose replacement couldn't be written"() {
    given: "the warnings can't be written"
      def failing = new NotificationSqlApi(convertUtils) {
        @Override
        protected void insertAlone(DbNotification notification) {
          if (notification.severity == 'WARNING') throw new RuntimeException('the database said no')
          super.insertAlone(notification)
        }
      }
      failing.clock = Clock.fixed(now, ZoneOffset.UTC)
      def fiona = person('Fiona')
      def t = token(fiona, Duration.ofDays(20))
      commit()
      failing.produceTokenExpiryNotifications(now)
    when: "two weeks later the warning should replace the notice"
      failing.produceTokenExpiryNotifications(now.plus(Duration.ofDays(14)))
    then: "it couldn't, so the notice is still there"
      openAbout(t.id)*.severity == ['INFO']
    when: "the next run can write it"
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(14)))
    then:
      openAbout(t.id)*.severity == ['WARNING']
  }

  def "revoking all of a person's tokens leaves the notice about a token that had already expired open"() {
    given:
      def juad = person('Juad')
      def active = token(juad, Duration.ofDays(3), 'tofu')
      def expired = token(juad, Duration.ofDays(-2), 'char-siu')
      commit()
      api.produceTokenExpiryNotifications(now)
    expect:
      openAbout(expired.id)*.code == ['token.expired']
    when:
      tokens.revokeAll(juad.id, juad.id)
    then: "only the token it revoked has its notice resolved"
      openAbout(active.id).isEmpty()
      openAbout(expired.id)*.code == ['token.expired']
  }

  def "resetting an admin service account's token resolves the notice about its expired token, as it is replaced"() {
    given:
      def sa = person('Abu Chicken Kwong', PersonType.SERVICEACCOUNT)
      def expired = token(sa, Duration.ofDays(-2))
      commit()
      api.produceTokenExpiryNotifications(now)
      def people = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi, tokens)
    expect:
      !openAbout(expired.id).isEmpty()
    when:
      people.resetServicePersonToken(sa.id)
    then:
      openAbout(expired.id).isEmpty()
  }

  @Unroll
  def "a token isn't left revoked with its notices open when they can't be resolved: #operation"() {
    given:
      def uni = person('Uni')
      def t = token(uni, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
    when: "the notifications can't be updated"
      renameTable('fh_notification', 'fh_notification_away')
      if (operation == 'revoke') tokens.revoke(uni.id, t.id, uni.id) else tokens.revokeAll(uni.id, uni.id)
    then:
      thrown(Exception)
      whenRevoked(t.id) == null
    cleanup:
      renameTable('fh_notification_away', 'fh_notification')
    where:
      operation << ['revoke', 'revokeAll']
  }

  void renameTable(String from, String to) {
    db.sqlUpdate("ALTER TABLE ${from} RENAME TO ${to}".toString()).execute()
  }

  @CompileStatic
  static Instant whenRevoked(UUID tokenId) {
    return new QDbPersonalAccessToken().id.eq(tokenId).findOne().whenRevoked
  }

  def "reading and dismissing are per person, and the count follows them"() {
    given: "a superadmin's notification seen by two superadmins"
      def other = person('Sethratanapong')
      def superusers = groupSqlApi.findOrganizationAdminGroup(org.id, Opts.empty()).id
      groupSqlApi.systemAddPersonsToGroup(superusers, [other.id], Opts.empty())
      def sa = person('Char Siu', PersonType.SERVICEACCOUNT)
      def t = token(sa, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      def id = api.list(other.id).find { it.subjectId == t.id }.id
      def superCount = api.unreadCount(superuser)
      def otherCount = api.unreadCount(other.id)
    when:
      def read = api.markRead(other.id, id)
    then:
      read
      api.unreadCount(other.id) == otherCount - 1
      api.unreadCount(superuser) == superCount
      api.list(other.id).find { it.id == id }.read
      !api.list(superuser).find { it.id == id }.read
    when:
      api.dismiss(other.id, id)
    then:
      api.list(other.id).every { it.id != id }
      api.list(superuser).any { it.id == id }
    and: "marking it twice is fine"
      api.markRead(other.id, id)
      api.dismiss(other.id, id)
    cleanup: "the data is committed, so later specs would count an extra superuser"
      groupSqlApi.deletePersonFromGroup(superusers, other.id, Opts.empty())
      commit()
  }

  def "a notification not addressed to someone can't be marked by them"() {
    given:
      def ling = person('Ling')
      def orm = person('Orm')
      def t = token(ling, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      def id = api.list(ling.id)[0].id
    expect:
      !api.markRead(orm.id, id)
      !api.dismiss(orm.id, id)
      !api.markRead(ling.id, UUID.randomUUID())
      readRowsOf(orm.id) == 0
  }

  def "resolved notifications are deleted after a while, with their read state"() {
    given:
      def uni = person('Uni')
      def t = token(uni, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      api.markRead(uni.id, api.list(uni.id)[0].id)
      tokens.revoke(uni.id, t.id, uni.id)
    when:
      def early = api.deleteResolvedBefore(now.minus(Duration.ofDays(1)), 1000)
      def later = api.deleteResolvedBefore(now.plus(Duration.ofDays(1)), 1000)
    then:
      early == 0
      later >= 1
      about(t.id).isEmpty()
      readRowsOf(uni.id) == 0
  }

  def "only one server holds a job's lease until it runs out"() {
    given:
      def job = ranName()
    expect:
      api.takeLease(job, 'kwong', now, now.plusSeconds(60))
      api.takeLease(job, 'kwong', now.plusSeconds(10), now.plusSeconds(70))
      !api.takeLease(job, 'orm', now.plusSeconds(20), now.plusSeconds(80))
      api.takeLease(job, 'orm', now.plusSeconds(71), now.plusSeconds(131))
      !api.takeLease(job, 'kwong', now.plusSeconds(72), now.plusSeconds(132))
  }

  def "the job does nothing on a server without the lease"() {
    given:
      def job = new NotificationJob(api)
      job.clock = Clock.fixed(now, ZoneOffset.UTC)
      api.takeLease(NotificationJob.LEASE, 'another server', now, now.plusSeconds(600))
    expect:
      job.run() == -1
    cleanup:
      deleteLease(NotificationJob.LEASE)
  }
}
