package io.featurehub.db.utils

import io.ebean.DB
import io.ebean.Database
import io.featurehub.db.model.DbAfterMigrationJob
import spock.lang.Specification

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The jobs a migration asks for run in order, once each, and a job is only marked done along with its work. These
 * commit for real (they don't run in a test's transaction), so each test removes its rows when it ends.
 */
class ComplexUpdateMigrationsSpec extends Specification {
  // a job's "work" in these tests is adding a row of its own, so a rolled back job leaves no row
  static final int WORK_ID_OFFSET = 1000

  Database db = DB.getDefault()
  ComplexUpdateMigrations migrations = new ComplexUpdateMigrations()
  Queue<String> ran = new ConcurrentLinkedQueue<>()

  def setup() {
    clean()
  }

  def cleanup() {
    clean()
  }

  void clean() {
    db.find(DbAfterMigrationJob).delete()
  }

  void job(int id, String name) {
    def job = new DbAfterMigrationJob()
    job.id = id
    job.jobName = name
    job.completed = false
    db.save(job)
  }

  boolean completed(int id) {
    return db.find(DbAfterMigrationJob, id).completed
  }

  boolean workDone(int id) {
    return db.find(DbAfterMigrationJob, id + WORK_ID_OFFSET) != null
  }

  // a runner for each job named in [known], which records it ran and does its work
  Closure runners(List<String> known, String failing = null) {
    return { DbAfterMigrationJob job ->
      if (!known.contains(job.jobName)) return null
      return {
        ran.add(job.jobName)
        def work = new DbAfterMigrationJob()
        work.id = job.id + WORK_ID_OFFSET
        work.jobName = "work-of-" + job.jobName
        work.completed = true
        db.save(work)
        if (job.jobName == failing) {
          throw new IllegalStateException("kwong")
        }
      }
    }
  }

  def "jobs run once each, in order, and are marked done"() {
    given:
      job(2, "orm")
      job(1, "ling")
    when:
      migrations.runJobs(db, runners(["ling", "orm"]))
    then:
      ran.toList() == ["ling", "orm"]
      completed(1) && completed(2)
      workDone(1) && workDone(2)
    when: "the server starts again"
      ran.clear()
      migrations.runJobs(db, runners(["ling", "orm"]))
    then: "nothing runs again"
      ran.isEmpty()
  }

  def "a job this server doesn't know is left for a newer one, and so are the jobs after it"() {
    given:
      job(1, "ling")
      job(2, "from-a-later-version")
      job(3, "orm")
    when:
      migrations.runJobs(db, runners(["ling", "orm"]))
    then:
      ran.toList() == ["ling"]
      completed(1)
      !completed(2)
      !completed(3)
    when: "a newer server, that knows it, starts"
      migrations.runJobs(db, runners(["ling", "from-a-later-version", "orm"]))
    then:
      ran.toList() == ["ling", "from-a-later-version", "orm"]
      completed(2) && completed(3)
  }

  def "a job that fails has its work rolled back and isn't marked done, and the jobs after it wait"() {
    given:
      job(1, "ling")
      job(2, "chago")
      job(3, "orm")
    when:
      migrations.runJobs(db, runners(["ling", "chago", "orm"], "chago"))
    then:
      ran.toList() == ["ling", "chago"]
      completed(1) && workDone(1)
      !completed(2) && !workDone(2)
      !completed(3)
    when: "the next start, once it works"
      ran.clear()
      migrations.runJobs(db, runners(["ling", "chago", "orm"]))
    then:
      ran.toList() == ["chago", "orm"]
      completed(2) && workDone(2) && completed(3)
  }

  def "of two servers starting together, only one runs each job"() {
    given:
      (1..5).each { job(it, "job-$it") }
      def start = new CountDownLatch(1)
      def known = (1..5).collect { "job-$it".toString() }
      def slowRunners = { DbAfterMigrationJob job ->
        def runner = runners(known).call(job)
        return runner == null ? null : { Thread.sleep(50); runner.run() } as Runnable
      }
      def servers = (1..2).collect {
        Thread.start {
          start.await(5, TimeUnit.SECONDS)
          migrations.runJobs(db, slowRunners)
        }
      }
    when:
      start.countDown()
      servers*.join(10_000)
    then: "each job ran once, in order"
      ran.toList() == known
      (1..5).every { completed(it) }
  }

  // work done on every start after a job has run: a row of its own, so a rolled back run leaves none
  Runnable everyStartWork(int workId, boolean failing = false) {
    return {
      ran.add("every-start")
      def work = new DbAfterMigrationJob()
      work.id = workId
      work.jobName = "every-start-work"
      work.completed = true
      db.save(work)
      if (failing) {
        throw new IllegalStateException("fwend")
      }
    } as Runnable
  }

  def "work for every start runs, in a transaction of its own, once its job is done"() {
    given:
      job(1, "ling")
      migrations.runJobs(db, runners(["ling"]))
    when:
      migrations.runOnEveryStart(db, "ling", everyStartWork(2001))
    then:
      ran.toList() == ["ling", "every-start"]
      db.find(DbAfterMigrationJob, 2001) != null
    when: "the server starts again"
      db.find(DbAfterMigrationJob, 2001).delete()
      migrations.runOnEveryStart(db, "ling", everyStartWork(2001))
    then: "it runs again"
      ran.toList() == ["ling", "every-start", "every-start"]
      db.find(DbAfterMigrationJob, 2001) != null
  }

  def "work for every start waits until its job is done, as the job does it the first time"() {
    given:
      job(1, "orm")
    when: "the job hasn't run, or isn't there"
      migrations.runOnEveryStart(db, "orm", everyStartWork(2002))
      migrations.runOnEveryStart(db, "kwong", everyStartWork(2003))
    then:
      ran.isEmpty()
  }

  def "work for every start that fails is rolled back, and the server goes on starting"() {
    given:
      job(1, "isaan")
      migrations.runJobs(db, runners(["isaan"]))
    when:
      migrations.runOnEveryStart(db, "isaan", everyStartWork(2004, true))
    then:
      noExceptionThrown()
      ran.toList() == ["isaan", "every-start"]
      db.find(DbAfterMigrationJob, 2004) == null
  }

  def "if the database can't say whether the job is done, the server still goes on starting"() {
    given:
      Database failing = Mock(Database) {
        _ >> { throw new IllegalStateException("kohn kaen") }
      }
    when:
      migrations.runOnEveryStart(failing, "ling", everyStartWork(2005))
    then:
      noExceptionThrown()
      ran.isEmpty()
  }
}
