package io.featurehub.db.services

import io.ebean.TxScope
import io.ebean.test.LoggedSql
import groovy.transform.CompileStatic
import io.featurehub.db.api.NotificationApi
import io.featurehub.db.api.Opts
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbGroupMember
import io.featurehub.db.model.DbGroupMemberKey
import io.featurehub.db.model.DbNotification
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPersonalAccessToken
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbJobLease
import io.featurehub.db.model.query.QDbNotification
import io.featurehub.db.model.query.QDbNotificationRead
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbPersonalAccessToken
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.metrics.MetricsCollector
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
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

  /**
   * a token of [owner] expiring [expiresIn] from now, made [age] ago: long enough by default that no threshold is
   * skipped for having been there when it was made
   */
  DbPersonalAccessToken token(DbPerson owner, Duration expiresIn, String name = 'kwong pastry',
                              Duration age = Duration.ofDays(90)) {
    def t = new DbPersonalAccessToken()
    t.person = owner
    t.organization = findOrganization()
    t.name = name
    t.tokenHash = UUID.randomUUID().toString().replace('-', '') + UUID.randomUUID().toString().replace('-', '')
    t.tokenHint = 'fhp_ling'
    t.scopes = 'read'
    t.whenExpires = now.plus(expiresIn)
    db.save(t)
    madeAt(t.id, now.minus(age))
    db.refresh(t)
    return t
  }

  /** when each notification about the token was resolved, read from the database rather than the beans loaded */
  @CompileStatic
  static List<Instant> resolvedAt(UUID tokenId) {
    return new QDbNotification().select(QDbNotification.Alias.whenResolved).subjectId.eq(tokenId)
      .findSingleAttributeList() as List<Instant>
  }

  @CompileStatic
  static void madeAt(UUID tokenId, Instant when) {
    new QDbPersonalAccessToken().id.eq(tokenId).asUpdate().set('whenCreated', when).update()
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

  /** how many notifications have failed to be written: a failure is caught and counted, not thrown */
  static double writeFailures() {
    return MetricsCollector.counters['mr_notification_write_failures']?.get() ?: 0d
  }

  /**
   * a server whose write of each notice waits, once it has chosen it, until [go] is released, after counting down
   * [entered]; it fails the test if it isn't released in time, rather than writing in the wrong order
   */
  NotificationSqlApi heldServer(CountDownLatch entered, CountDownLatch go) {
    return new NotificationSqlApi(convertUtils) {
      @Override
      protected void insertAlone(DbNotification notification) {
        entered.countDown()
        if (!go.await(10, TimeUnit.SECONDS)) throw new IllegalStateException('the held write was never released')
        super.insertAlone(notification)
      }
    }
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
  static UUID superusersGroupOf(UUID superuserId) {
    return new QDbGroup().whenArchived.isNull().adminGroup.isTrue().owningPortfolio.isNull()
      .groupMembers.person.id.eq(superuserId).findOne().id
  }

  @CompileStatic
  static void removeFromGroup(UUID personId, UUID groupId) {
    new QDbGroupMember().person.id.eq(personId).group.id.eq(groupId).delete()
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

  def "a token made with the default lifetime isn't said to be expiring until its last threshold"() {
    given:
      def orm = person('Orm Kornaphat')
      def t = token(orm, Duration.ofDays(30), 'chago', Duration.ZERO)
      commit()
    when: "it has just been made"
      api.produceTokenExpiryNotifications(now)
    then:
      about(t.id).isEmpty()
      api.list(orm.id).isEmpty()
    when: "it is within 7 days of expiring"
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(24)))
    then:
      def open = openAbout(t.id)
      open.size() == 1
      open[0].severity == 'WARNING'
      open[0].params.thresholdDays == '7'
  }

  def "a token made within both thresholds gets no expiring notice, only the expired one"() {
    given:
      def orm = person('Fiona')
      def t = token(orm, Duration.ofDays(5), 'tofu', Duration.ZERO)
      commit()
    when:
      api.produceTokenExpiryNotifications(now)
    then:
      about(t.id).isEmpty()
    when:
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(6)))
    then:
      openAbout(t.id)*.code == ['token.expired']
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

  def "writing a notice locks the organisation, then its token, the order a reset of the token takes them in"() {
    given:
      token(person('Orm Kornaphat'), Duration.ofDays(5))
      commit()
    when:
      List<String> sql
      LoggedSql.start()
      try {
        api.produceTokenExpiryNotifications(now)
      } finally {
        sql = LoggedSql.stop()
      }
      def organisation = sql.findIndexOf { it.contains('from fh_organization ') && it.contains('for update') }
      def token = sql.findIndexOf { it.contains('from fh_personal_access_token ') && it.contains('for update') }
    then:
      organisation >= 0
      token > organisation
  }

  def "two servers writing the same notice at the same moment leave one, and neither fails"() {
    given: "a token due a notice"
      def orm = person('Orm Kornaphat')
      def t = token(orm, Duration.ofDays(5))
      commit()
    and: "two servers that both get past the check for an existing notice before either writes"
      def bothChecked = new CyclicBarrier(2)
      def servers = (1..2).collect {
        new NotificationSqlApi(convertUtils) {
          @Override
          protected void insertAlone(DbNotification notification) {
            bothChecked.await(10, TimeUnit.SECONDS)
            super.insertAlone(notification)
          }
        }
      }
    when:
      def failuresBefore = writeFailures()
      def failed = Collections.synchronizedList([])
      def written = Collections.synchronizedList([])
      def threads = servers.collect { server ->
        Thread.start {
          try {
            written.add(server.produceTokenExpiryNotifications(now))
          } catch (Throwable e) {
            failed.add(e)
          }
        }
      }
      threads*.join(20_000)
    then: "one wrote it, the other found it there, and neither failed to write"
      threads.every { !it.alive }
      failed.isEmpty()
      written.sort() == [0, 1]
      writeFailures() == failuresBefore
      about(t.id).size() == 1
  }

  def "a server that chose the 30-day notice, and only writes it after another wrote the 7-day one, writes nothing"() {
    given: "a token 20 days from expiring, so due the 30-day notice now and the 7-day one in two weeks"
      def ling = person('Lingling Kwong')
      def t = token(ling, Duration.ofDays(20))
      commit()
      def failuresBefore = writeFailures()
    and: "a server that has chosen the 30-day notice and is held before writing it"
      def entered = new CountDownLatch(1)
      def go = new CountDownLatch(1)
      def slow = heldServer(entered, go)
      Throwable failed = null
      Integer heldWrote = null
      def held = Thread.start {
        try {
          heldWrote = slow.produceTokenExpiryNotifications(now)
        } catch (Throwable e) {
          failed = e
        }
      }
      assert entered.await(10, TimeUnit.SECONDS)
    when: "another server, whose run is two weeks on, writes the 7-day notice first"
      new NotificationSqlApi(convertUtils).produceTokenExpiryNotifications(now.plus(Duration.ofDays(14)))
      commit()
    and: "the held server goes on"
      go.countDown()
      held.join(20_000)
    then: "it wrote nothing, didn't fail to write, and only the 7-day notice is open"
      !held.alive
      failed == null
      heldWrote == 0
      writeFailures() == failuresBefore
      openAbout(t.id)*.params*.thresholdDays == ['7']
    cleanup:
      go?.countDown()
      held?.join(20_000)
  }

  def "a server that chose the 7-day notice, and only writes it after another wrote the expired one, writes nothing"() {
    given: "a token 5 days from expiring, so due the 7-day notice now and the expired one in six days"
      def orm = person('Orm Kornaphat')
      def t = token(orm, Duration.ofDays(5))
      commit()
      def failuresBefore = writeFailures()
    and: "a server that has chosen the 7-day notice and is held before writing it"
      def entered = new CountDownLatch(1)
      def go = new CountDownLatch(1)
      def slow = heldServer(entered, go)
      Throwable failed = null
      Integer heldWrote = null
      def held = Thread.start {
        try {
          heldWrote = slow.produceTokenExpiryNotifications(now)
        } catch (Throwable e) {
          failed = e
        }
      }
      assert entered.await(10, TimeUnit.SECONDS)
    when: "another server, whose run is after the token expired, writes the expired notice first"
      new NotificationSqlApi(convertUtils).produceTokenExpiryNotifications(now.plus(Duration.ofDays(6)))
      commit()
    and: "the held server goes on"
      go.countDown()
      held.join(20_000)
    then: "it wrote nothing, and only the expired notice is open"
      !held.alive
      failed == null
      heldWrote == 0
      writeFailures() == failuresBefore
      openAbout(t.id)*.code == ['token.expired']
    cleanup:
      go?.countDown()
      held?.join(20_000)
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

  def "an expired token whose owner is archived while its notice is being written gets no open notice"() {
    given: "a token that expired yesterday"
      def chago = person('Chago')
      def t = token(chago, Duration.ofDays(-1))
      commit()
    and: "chago is archived after the producer read the token, just before its notice is written"
      def attempts = 0
      def racing = new NotificationSqlApi(convertUtils) {
        @Override
        protected void insertAlone(DbNotification notification) {
          // only chago's: the run also tries again the notices of other tests' tokens that were skipped
          if (notification.subjectId != t.id) {
            super.insertAlone(notification)
            return
          }
          attempts++
          // on a thread of its own, as an admin's request would be: here it would join the producer's transaction
          Thread.start { archiveStrategy.archivePerson(chago) }.join()
          super.insertAlone(notification)
        }
      }
      racing.clock = Clock.fixed(now, ZoneOffset.UTC)
    when:
      racing.produceTokenExpiryNotifications(now)
      chago.refresh()
    then: "it tried to write the notice, chago was archived first, and nothing was written"
      attempts == 1
      chago.whenArchived != null
      about(t.id).isEmpty()
  }

  def "marking a notification read that was deleted after it was found is as if it was never there"() {
    given: "it is found, then deleted before the read is written"
      def fiona = person('Fiona')
      def t = token(fiona, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      def notice = openAbout(t.id)[0]
      commit()
      def racing = new NotificationSqlApi(convertUtils) {
        @Override
        protected boolean isVisible(UUID personId, UUID notificationId) {
          def found = super.isVisible(personId, notificationId)
          // committed by someone else, as it would be in production
          def delete = db.beginTransaction(TxScope.requiresNew())
          try {
            deleteWithReads([notificationId])
            delete.commit()
          } finally {
            delete.end()
          }
          return found
        }
      }
      racing.clock = Clock.fixed(now, ZoneOffset.UTC)
    when: "the read is marked in its own transaction, as a request is, so the insert that fails doesn't end the test's"
      def marked
      def read = db.beginTransaction(TxScope.requiresNew())
      try {
        marked = racing.markRead(fiona.id, notice.id)
      } finally {
        read.end()
      }
    then:
      !marked
      about(t.id).isEmpty()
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
    and: "both say which portfolio the account is in, as the superadmins' notice has no portfolio to open it in"
      about(t.id)*.params*.accountPortfolioId.toSet() == [p.id.toString()].toSet()
    and: "the portfolio's admin sees it, and so does a superadmin, once each"
      api.list(admin.id).collect { it.audience } == [NotificationAudience.PORTFOLIO_ADMIN]
      api.list(superuser).findAll { it.subjectId == t.id }*.audience == [NotificationAudience.SUPERADMIN]
    and: "the account itself and an unrelated person see nothing"
      api.list(sa.id).isEmpty()
      api.list(person('Keep Silent').id).isEmpty()
  }

  def "an admin service account in its portfolio's admin group reads no notifications with its token"() {
    given:
      def p = portfolio()
      def admin = portfolioAdmin(p, 'Sirilak')
      def sa = person('Uni bot', PersonType.SERVICEACCOUNT)
      def other = person('Tofu bot', PersonType.SERVICEACCOUNT)
      groupSqlApi.systemAddPersonsToGroup(groupSqlApi.getPortfolioAdminGroup(p.id), [sa.id], Opts.empty())
      inGroupOf(p, other)
      def t = token(other, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      def notice = api.list(admin.id).find { it.subjectId == t.id }
    expect: "the portfolio's admins see the notice about the other account"
      notice.audience == NotificationAudience.PORTFOLIO_ADMIN
    and: "the account in their group sees nothing and can mark nothing"
      api.list(sa.id).isEmpty()
      api.unreadCount(sa.id) == 0
      !api.markRead(sa.id, notice.id)
      !api.dismiss(sa.id, notice.id)
  }

  def "an admin service account in the superadmins' group reads no notifications with its token"() {
    given:
      def sa = person('Juad bot', PersonType.SERVICEACCOUNT)
      groupSqlApi.systemAddPersonsToGroup(superusersGroupOf(superuser), [sa.id], Opts.empty())
      def other = person('Fiona bot', PersonType.SERVICEACCOUNT)
      def t = token(other, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      def notice = api.list(superuser).find { it.subjectId == t.id }
    expect:
      notice.audience == NotificationAudience.SUPERADMIN
    and:
      api.list(sa.id).isEmpty()
      api.unreadCount(sa.id) == 0
      !api.markRead(sa.id, notice.id)
      !api.dismiss(sa.id, notice.id)
    cleanup: "the other tests count the superadmins' group's members"
      removeFromGroup(sa.id, superusersGroupOf(superuser))
      commit()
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
    and: "it has no one portfolio to say it is in"
      about(t.id)[0].params.accountPortfolioId == null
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
      // resolved by the same clock the tokens were revoked by
      resolvedAt(expired.id) == [now]
  }

  def "resetting a person's password resolves the notices about the tokens it revokes, not one about a token already expired"() {
    given:
      def ling = person('Lingling Kwong')
      def active = token(ling, Duration.ofDays(3), 'juad')
      def expired = token(ling, Duration.ofDays(-2), 'char-siu')
      commit()
      api.produceTokenExpiryNotifications(now)
    expect:
      openAbout(active.id).size() == 1
      openAbout(expired.id)*.code == ['token.expired']
    when:
      new AuthenticationSqlApi(convertUtils).resetPassword(ling.id, 'always-wonder-1', superuser, false)
    then:
      openAbout(active.id).isEmpty()
      openAbout(expired.id)*.code == ['token.expired']
  }

  def "the expiring notice stays open for a recipient whose expired notice couldn't be written"() {
    given: "the expired notices can't be written"
      def failing = new NotificationSqlApi(convertUtils) {
        @Override
        protected void insertAlone(DbNotification notification) {
          if (notification.code == 'token.expired') throw new RuntimeException('the database said no')
          super.insertAlone(notification)
        }
      }
      failing.clock = Clock.fixed(now, ZoneOffset.UTC)
      def tofu = person('Tofu')
      def t = token(tofu, Duration.ofDays(3))
      commit()
      failing.produceTokenExpiryNotifications(now)
    when: "after it has expired"
      failing.produceTokenExpiryNotifications(now.plus(Duration.ofDays(4)))
    then: "the expiring notice is still there"
      openAbout(t.id)*.code == ['token.expiring']
    when: "the next run can write the expired one"
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(4)))
    then:
      openAbout(t.id)*.code == ['token.expired']
    when: "long after it expired, the producer no longer looks at it"
      def stale = person('Keep Silent')
      def old = token(stale, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(20)))
    then: "an expiring notice left open is resolved"
      openAbout(old.id)*.code == ['token.expired'] || openAbout(old.id).isEmpty()
      !openAbout(old.id).any { it.code == 'token.expiring' }
  }

  def "a reset admin service account's expired token doesn't get its notice again once resolved ones are deleted"() {
    given:
      def sa = person('Kwong Pastry', PersonType.SERVICEACCOUNT)
      def expired = token(sa, Duration.ofDays(-2))
      commit()
      api.produceTokenExpiryNotifications(now)
      def people = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi, tokens)
      people.resetServicePersonToken(sa.id)
    when: "resolved notices are deleted the next day, and the producer runs again"
      api.deleteResolvedBefore(now.plus(Duration.ofDays(1)), 1000)
      api.produceTokenExpiryNotifications(now)
    then:
      openAbout(expired.id).isEmpty()
    when: "once its token is past the window, the notice can go"
      api.clock = Clock.fixed(now.plus(Duration.ofDays(8)), ZoneOffset.UTC)
      def deleted = api.deleteResolvedBefore(now.plus(Duration.ofDays(8)), 1000)
    then:
      deleted >= 1
      about(expired.id).isEmpty()
  }

  def "a superadmin of another organisation only doesn't see this organisation's superadmin notifications"() {
    given:
      // this organisation's id, read while it is the only one, as ConvertUtils looks for exactly one
      def thisOrganisation = convertUtils.organizationId()
      def here = new NotificationSqlApi(Stub(Conversions) { organizationId() >> thisOrganisation })
      here.clock = Clock.fixed(now, ZoneOffset.UTC)
      def other = otherOrganisation()
      def orm = person('Orm')
      def otherSuperusers = new DbGroup.Builder().name('kornaphat').adminGroup(true).owningOrganization(other).whoCreated(orm).build()
      db.save(otherSuperusers)
      db.save(new DbGroupMember(new DbGroupMemberKey(orm.id, otherSuperusers.id)))
      def sa = person('Fwend', PersonType.SERVICEACCOUNT)
      def t = token(sa, Duration.ofDays(3))
      commit()
      here.produceTokenExpiryNotifications(now)
    expect: "a superadmin here sees it"
      here.list(superuser).any { it.subjectId == t.id }
    and: "they don't"
      here.list(orm.id).isEmpty()
      here.unreadCount(orm.id) == 0
      !here.dismiss(orm.id, here.list(superuser).find { it.subjectId == t.id }.id)
    cleanup: "open source has one organisation, which the other tests rely on"
      removeGroupAndOrganisation(otherSuperusers.id, other.id)
      commit()
  }

  @CompileStatic
  static void removeGroupAndOrganisation(UUID groupId, UUID orgId) {
    new QDbGroupMember().group.id.eq(groupId).delete()
    new QDbGroup().id.eq(groupId).delete()
    new QDbOrganization().id.eq(orgId).delete()
  }

  def "the admins of a portfolio an admin service account has left have its notices resolved"() {
    given:
      def first = portfolio()
      def second = portfolio()
      def firstAdmin = portfolioAdmin(first, 'Isaan')
      def secondAdmin = portfolioAdmin(second, 'Khon Kaen')
      def sa = person('Always Wonder', PersonType.SERVICEACCOUNT)
      def group = groupSqlApi.createGroup(first.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.systemAddPersonsToGroup(group.id, [sa.id], Opts.empty())
      def t = token(sa, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
    expect:
      api.list(firstAdmin.id)*.subjectId == [t.id]
    when: "it moves to the second portfolio"
      groupSqlApi.deletePersonFromGroup(group.id, sa.id, Opts.empty())
      def secondGroup = groupSqlApi.createGroup(second.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.systemAddPersonsToGroup(secondGroup.id, [sa.id], Opts.empty())
      commit()
      api.produceTokenExpiryNotifications(now)
    then:
      api.list(firstAdmin.id).isEmpty()
      api.list(secondAdmin.id)*.subjectId == [t.id]
    when: "it moves back to the first portfolio only"
      groupSqlApi.deletePersonFromGroup(secondGroup.id, sa.id, Opts.empty())
      groupSqlApi.systemAddPersonsToGroup(group.id, [sa.id], Opts.empty())
      commit()
      api.produceTokenExpiryNotifications(now)
    then: "its admins are told again"
      api.list(firstAdmin.id)*.subjectId == [t.id]
      api.list(secondAdmin.id).isEmpty()
  }

  def "the superadmins' notice follows the portfolio an admin service account is in, and stays read"() {
    given:
      def first = portfolio()
      def second = portfolio()
      def sa = person('Chago', PersonType.SERVICEACCOUNT)
      def group = groupSqlApi.createGroup(first.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.systemAddPersonsToGroup(group.id, [sa.id], Opts.empty())
      def t = token(sa, Duration.ofDays(3))
      commit()
      api.produceTokenExpiryNotifications(now)
      def notice = { -> api.list(superuser).find { it.subjectId == t.id } }
      api.markRead(superuser, notice().id)
    expect:
      notice().params.accountPortfolioId == first.id.toString()
    when: "it moves to the second portfolio, at the same threshold"
      groupSqlApi.deletePersonFromGroup(group.id, sa.id, Opts.empty())
      def secondGroup = groupSqlApi.createGroup(second.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.systemAddPersonsToGroup(secondGroup.id, [sa.id], Opts.empty())
      commit()
      api.produceTokenExpiryNotifications(now)
    then:
      notice().params.accountPortfolioId == second.id.toString()
      notice().read
    when: "it is in both"
      groupSqlApi.systemAddPersonsToGroup(group.id, [sa.id], Opts.empty())
      commit()
      api.produceTokenExpiryNotifications(now)
    then: "there is no one portfolio to open it in"
      !notice().params.containsKey('accountPortfolioId')
      notice().read
    when: "it is in the first only, long after its token expired"
      groupSqlApi.deletePersonFromGroup(secondGroup.id, sa.id, Opts.empty())
      commit()
      expiresAt(t.id, now.minus(Duration.ofDays(1)))
      commit()
      api.produceTokenExpiryNotifications(now)
      api.markRead(superuser, notice().id)
      groupSqlApi.deletePersonFromGroup(group.id, sa.id, Opts.empty())
      groupSqlApi.systemAddPersonsToGroup(secondGroup.id, [sa.id], Opts.empty())
      commit()
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(10)))
    then: "its open expired notice follows it too"
      notice().code == 'token.expired'
      notice().params.accountPortfolioId == second.id.toString()
      notice().read
  }

  def "the admins of a portfolio an admin service account leaves long after its token expired don't keep its notice"() {
    given:
      def first = portfolio()
      def second = portfolio()
      def firstAdmin = portfolioAdmin(first, 'Ormkorn')
      def sa = person('Keep Silent', PersonType.SERVICEACCOUNT)
      def group = groupSqlApi.createGroup(first.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.systemAddPersonsToGroup(group.id, [sa.id], Opts.empty())
      def t = token(sa, Duration.ofDays(-2))
      commit()
      api.produceTokenExpiryNotifications(now)
    expect:
      api.list(firstAdmin.id)*.subjectId == [t.id]
    when: "it moves to the second portfolio when its token expired longer ago than notices are written for"
      groupSqlApi.deletePersonFromGroup(group.id, sa.id, Opts.empty())
      def secondGroup = groupSqlApi.createGroup(second.id, new CreateGroup().name(ranName()), superPerson)
      groupSqlApi.systemAddPersonsToGroup(secondGroup.id, [sa.id], Opts.empty())
      commit()
      api.produceTokenExpiryNotifications(now.plus(Duration.ofDays(10)))
    then:
      api.list(firstAdmin.id).isEmpty()
  }

  @CompileStatic
  static void expiresAt(UUID tokenId, Instant when) {
    new QDbPersonalAccessToken().id.eq(tokenId).asUpdate().set('whenExpires', when).update()
  }

  @CompileStatic
  static void revokedAt(UUID tokenId, Instant when) {
    new QDbPersonalAccessToken().id.eq(tokenId).asUpdate().set('whenRevoked', when).update()
  }

  def "a token revoked after the producer read it doesn't get a notice"() {
    given: "the token is revoked, and committed, just before its notice is written"
      def racing = new NotificationSqlApi(convertUtils) {
        @Override
        protected void insertAlone(DbNotification notification) {
          def revoke = db.beginTransaction(TxScope.requiresNew())
          try {
            revokedAt(notification.subjectId, now)
            revoke.commit()
          } finally {
            revoke.end()
          }
          super.insertAlone(notification)
        }
      }
      racing.clock = Clock.fixed(now, ZoneOffset.UTC)
      def tofu = person('Tofu')
      def t = token(tofu, Duration.ofDays(3))
      commit()
    when:
      def written = racing.produceTokenExpiryNotifications(now)
    then:
      written == 0
      openAbout(t.id).isEmpty()
      whenRevoked(t.id) != null
  }

  def "resetting an admin service account before its expired token's notice is written means none is written"() {
    given:
      def sa = person('Char Siu', PersonType.SERVICEACCOUNT)
      def expired = token(sa, Duration.ofDays(-2))
      commit()
      def people = new PersonSqlApi(db, convertUtils, archiveStrategy, groupSqlApi, tokens)
    when: "it is reset before the producer has run"
      people.resetServicePersonToken(sa.id)
      commit()
      api.produceTokenExpiryNotifications(now)
    then: "the token it replaced isn't said to have expired"
      openAbout(expired.id).isEmpty()
      whenRevoked(expired.id) == now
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
      // committed, so the rollback of the failed revocation doesn't undo it on a database with transactional DDL
      commit()
      if (operation == 'revoke') tokens.revoke(uni.id, t.id, uni.id) else tokens.revokeAll(uni.id, uni.id)
    then:
      thrown(Exception)
      whenRevoked(t.id) == null
    cleanup:
      renameTable('fh_notification_away', 'fh_notification')
      commit()
    where:
      operation << ['revoke', 'revokeAll']
  }

  void renameTable(String from, String to) {
    db.sqlUpdate("ALTER TABLE ${from} RENAME TO ${to}".toString()).execute()
  }

  @CompileStatic
  static Instant whenRevoked(UUID tokenId) {
    // the column, not a bean the persistence context may already hold
    return new QDbPersonalAccessToken().select(QDbPersonalAccessToken.Alias.whenRevoked).id.eq(tokenId)
      .findSingleAttribute() as Instant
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

  def "a server shutting down gives up its lease, so another can run the job straight away"() {
    given:
      def job = new NotificationJob(api)
      job.clock = Clock.fixed(now, ZoneOffset.UTC)
      job.started()
      api.takeLease(NotificationJob.LEASE, job.holder, now, now.plusSeconds(7200))
    when:
      job.shutdown()
    then:
      api.takeLease(NotificationJob.LEASE, 'orm', now, now.plusSeconds(60))
    cleanup:
      deleteLease(NotificationJob.LEASE)
  }

  def "a server shutting down leaves another's lease alone"() {
    given:
      def job = new NotificationJob(api)
      job.clock = Clock.fixed(now, ZoneOffset.UTC)
      job.started()
      api.takeLease(NotificationJob.LEASE, 'kwong', now, now.plusSeconds(600))
    when:
      job.shutdown()
    then:
      !api.takeLease(NotificationJob.LEASE, 'orm', now.plusSeconds(10), now.plusSeconds(60))
    cleanup:
      deleteLease(NotificationJob.LEASE)
  }

  def "a lease that can't be given up doesn't stop the server shutting down"() {
    given:
      def broken = Mock(NotificationApi)
      def job = new NotificationJob(broken)
      job.started()
    when:
      job.shutdown()
    then:
      1 * broken.releaseLease(NotificationJob.LEASE, job.holder, _) >> { throw new RuntimeException('chago') }
      noExceptionThrown()
  }
}
