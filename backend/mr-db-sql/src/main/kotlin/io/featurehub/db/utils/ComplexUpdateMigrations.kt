package io.featurehub.db.utils

import io.ebean.Database
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.db.api.SystemConfigApi
import io.featurehub.db.model.DbAfterMigrationJob
import io.featurehub.db.model.query.QDbAfterMigrationJob
import io.featurehub.db.services.EnvironmentLabelBackfill
import io.featurehub.db.services.FeatureValueBackfill
import io.featurehub.db.services.InternalServiceAccountApi
import io.featurehub.db.services.UnsafeRegexStrategies
import org.glassfish.hk2.api.ServiceLocator
import org.glassfish.jersey.server.spi.Container
import org.glassfish.jersey.server.spi.ContainerLifecycleListener
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Runs the jobs a database migration asks for (rows in fh_after_mig_job) that plain SQL can't do, in id order, once
 * each. Each job runs in its own transaction along with marking it done, so a job is either done and marked, or
 * neither: a job that fails, or a server that stops part way through one, leaves it to run again on the next start.
 * That transaction holds a lock on every job not yet done, so of several servers starting together only one runs
 * them; the others find them locked and go on starting. Do not run long jobs here, as the server waits for them.
 */
class ComplexUpdateMigrations : ContainerLifecycleListener {
  private val log: Logger = LoggerFactory.getLogger(ComplexUpdateMigrations::class.java)

  override fun onStartup(container: Container) {
    startUp(container.applicationHandler.injectionManager.getInstance(ServiceLocator::class.java))
  }

  /**
   * Runs the jobs not yet done, then the work done on every start after a job.
   */
  fun startUp(injector: ServiceLocator) {
    val db = injector.getService(Database::class.java)
    val justRun = runJobs(db) { job -> jobRunner(job.jobName, injector) }

    // a server from before the move can still add tokens to move (during a rolling upgrade, or after a rollback)
    runOnEveryStart(db, "migrate-admin-service-account-tokens", justRun) {
      injector.getService(PersonalAccessTokenApi::class.java).migrateAdminServiceAccountLogins()
    }

    // people whose addresses differ only in their capitals keep them until an admin changes one: say so on every start
    runOnEveryStart(db, "lowercase-emails") { LowerCaseEmails(db).logClashes() }

    // an environment the job couldn't do is left for a later start, and a server from before every feature had a value
    // in every environment can still leave some out (during a rolling upgrade, or after a rollback)
    runOnEveryStart(db, "backfill-feature-values", justRun) { featureValueBackfill(injector).backfill() }

    // likewise an environment marked production that the job couldn't label, or that an older server marked
    runOnEveryStart(db, "environment-production-labels", justRun) { environmentLabelBackfill(injector).backfill(false) }

    // and a strategy the job couldn't disable, or that an older server turned on again
    runOnEveryStart(db, "disable-unsafe-regex-strategies", justRun) { unsafeRegexStrategies(injector).disableAll() }
  }

  // made here unless a server binds its own (one that records each value's organisation, say)
  private fun featureValueBackfill(injector: ServiceLocator): FeatureValueBackfill =
    injector.getService(FeatureValueBackfill::class.java) ?: injector.createAndInitialize(FeatureValueBackfill::class.java)

  private fun environmentLabelBackfill(injector: ServiceLocator): EnvironmentLabelBackfill =
    injector.getService(EnvironmentLabelBackfill::class.java)
      ?: injector.createAndInitialize(EnvironmentLabelBackfill::class.java)

  // made here unless a server binds its own (one that sets each organisation for what it reads and saves, say)
  private fun unsafeRegexStrategies(injector: ServiceLocator): UnsafeRegexStrategies =
    injector.getService(UnsafeRegexStrategies::class.java) ?: injector.createAndInitialize(UnsafeRegexStrategies::class.java)

  /**
   * Runs [task] in a transaction of its own, if the job named [afterJob] is done: work that job does the first time,
   * and that needs doing again on every start after it. A failure is logged and rolled back, and the server carries
   * on starting, as it does when a job fails.
   *
   * @param justRun the jobs run on this start (see [runJobs]). If [afterJob] is one of them, this has nothing to add
   * until the next start
   */
  @JvmOverloads
  fun runOnEveryStart(db: Database, afterJob: String, justRun: Set<String> = setOf(), task: Runnable) {
    if (justRun.contains(afterJob)) return

    try {
      // inside the try: if the database can't even say whether the job is done, the server still goes on starting
      if (!QDbAfterMigrationJob(db).jobName.eq(afterJob).completed.isTrue.exists()) return

      db.beginTransaction().use { tx ->
        task.run()
        tx.commit()
      }
    } catch (ex: Exception) {
      log.error("work run on every start after the after-migration job {} failed; it will be tried again on the next start",
        afterJob, ex)
    }
  }

  /**
   * @param runnerFor gives what runs a job, or null for a job this server doesn't know (one added by a later
   * version, while an older server is still running)
   * @return the names of the jobs run and marked done
   */
  fun runJobs(db: Database, runnerFor: (DbAfterMigrationJob) -> Runnable?): Set<String> {
    val done = mutableSetOf<String>()
    while (true) {
      val tx = db.beginTransaction()
      try {
        // every job not yet done is locked, so no other server starts any of them, and they stay in order
        val job = QDbAfterMigrationJob().completed.isFalse.orderBy().id.asc().forUpdateSkipLocked().findList()
          .firstOrNull() ?: return done

        val runner = runnerFor(job)
        if (runner == null) {
          // a newer server will run it: marking it done here would mean it never runs. Those after it wait for it.
          log.warn("after-migration job {} ({}) is not known to this server, so it and any after it are left to run later",
            job.id, job.jobName)
          return done
        }

        log.info("running after-migration job {} ({})", job.id, job.jobName)
        runner.run()
        job.isCompleted = true
        job.save()
        tx.commit()
        done.add(job.jobName)
        log.info("after-migration job {} ({}) is done", job.id, job.jobName)
      } catch (ex: Exception) {
        log.error("an after-migration job failed; it, and any after it, will be tried again on the next start", ex)
        return done
      } finally {
        tx.end()
      }
    }
  }

  private fun jobRunner(jobName: String, injector: ServiceLocator): Runnable? {
    return when (jobName) {
      "upgrade-rollout-strategies", "upgrade-rollout-strategies2" -> Runnable {
        injector.getService(FeatureApi::class.java).release1_5_11_strategy_update()
      }
      "allocate-service-account-persons" -> Runnable {
        injector.getService(InternalServiceAccountApi::class.java).ensure_service_accounts_have_person()
      }
      "migrate-webhook-env-info" -> Runnable {
        injector.getService(EnvironmentApi::class.java).migrateWebhookEnvInfo()
      }
      "encrypt-stored-webhook-secrets" -> Runnable {
        injector.getService(EnvironmentApi::class.java).encryptStoredWebhookSecrets()
        injector.getService(SystemConfigApi::class.java)?.encryptStoredSecrets()
      }
      "migrate-admin-service-account-tokens" -> Runnable {
        injector.getService(PersonalAccessTokenApi::class.java).migrateAdminServiceAccountLogins()
      }
      "lowercase-emails" -> Runnable {
        LowerCaseEmails(injector.getService(Database::class.java)).lowerCase()
      }
      "backfill-feature-values" -> Runnable { featureValueBackfill(injector).backfill() }
      "environment-production-labels" -> Runnable { environmentLabelBackfill(injector).backfill() }
      "disable-unsafe-regex-strategies" -> Runnable { unsafeRegexStrategies(injector).disableAll() }
      else -> null
    }
  }

  override fun onReload(container: Container) {}
  override fun onShutdown(container: Container) {}
}
