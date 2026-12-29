package io.featurehub.db.services

import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.dacha.model.PublishAction
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.mr.events.common.CacheSource
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * The after-migration job `backfill-feature-values`. Every feature now has a value in every environment of its
 * application, but data written before that is missing some: string, number and JSON features had none until someone
 * first saved one, and no feature had one in an environment made while it was archived. This makes each missing one.
 *
 * A value made here has no value and is unlocked and not retired, which is what Edge served for a missing value, so
 * SDKs see what they saw before. Each gets a history entry, in the name of a superuser of the organisation (or, in one
 * with none, of whoever made the application), but no webhook, and each environment given values is published to Edge
 * once (one that is unpublished, or in an archived organisation, isn't published). An environment that can't be done
 * is logged and left as it was, so the others, and the after-migration jobs after this one, still run. It runs again on
 * every start after the job is done (see [io.featurehub.db.utils.ComplexUpdateMigrations]), which makes the values of an
 * environment left out, and any an older server left missing during a rolling upgrade.
 *
 * Each environment is done in a transaction of its own, so a large database is done a piece at a time, and a server
 * stopped part way through carries on from where it was the next time the job runs: an environment with all its
 * values has nothing more made.
 */
open class FeatureValueBackfill @Inject constructor(
  private val conversions: Conversions,
  private val internalFeatureApi: InternalFeatureApi,
  private val internalPersonApi: InternalPersonApi,
  private val cacheSource: CacheSource,
) {
  private val log: Logger = LoggerFactory.getLogger(FeatureValueBackfill::class.java)

  /**
   * @return how many values were made
   */
  fun backfill(): Int {
    if (!conversions.hasOrganisation()) return 0

    val blame = mutableMapOf<UUID, DbPerson?>()
    var made = 0
    var environments = 0
    var failed = 0

    // only the environments missing a value, as this runs on every start and most starts find none (t0 is the environment)
    val environmentsAndOrganisations = QDbEnvironment().whenArchived.isNull
      .raw(
        "exists (select 1 from fh_app_feature af where af.fk_app_id = t0.fk_app_id and af.when_archived is null " +
          "and not exists (select 1 from fh_env_feature_strategy fv where fv.fk_feature_id = af.id " +
          "and fv.fk_environment_id = t0.id))"
      )
      .findList()
      .map { it.id to it.parentApplication.portfolio.organization.id }

    if (environmentsAndOrganisations.isNotEmpty()) {
      log.info("making the missing feature values of {} environments", environmentsAndOrganisations.size)
    }

    environmentsAndOrganisations.forEachIndexed { index, (envId, orgId) ->
      // one environment that can't be done mustn't stop the rest, nor the after-migration jobs after this one: it is
      // left as it was, and the run on a later start makes its values
      val count = try {
        inOrganisation(orgId) { backfillEnvironment(envId, blame) }
      } catch (e: DuplicateKeyException) {
        // someone set one of its values as they were being made. What is still missing is made on the next start
        log.info("a feature value of environment {} was set while its missing ones were being made", envId)
        0
      } catch (e: Exception) {
        log.error("could not make the missing feature values of environment {}: it is left as it was", envId, e)
        failed++
        0
      }
      if (count > 0) {
        made += count
        environments++
      }
      // the server is waiting for this, so show that it is getting on with it
      if ((index + 1) % PROGRESS_EVERY == 0) {
        log.info("{} of {} environments done, with {} feature values made", index + 1, environmentsAndOrganisations.size, made)
      }
    }

    log.info("made {} missing feature values in {} environments", made, environments)
    if (failed > 0) {
      log.error("{} environments could not be given their missing feature values (see above)", failed)
    }
    return made
  }

  /**
   * Runs [work], the backfill of one environment of organisation [orgId], in that organisation: where the values made
   * record their organisation, it is set for them here.
   */
  protected open fun <T> inOrganisation(orgId: UUID, work: () -> T): T = work()

  @Transactional(type = TxType.REQUIRES_NEW)
  open fun backfillEnvironment(envId: UUID, blame: MutableMap<UUID, DbPerson?>): Int {
    // locked, so of servers starting together one makes its values, and the others wait and then find none missing
    val env = QDbEnvironment().id.eq(envId).whenArchived.isNull.forUpdate().findOne() ?: return 0

    val withValues = QDbFeatureValue().select(QDbFeatureValue.Alias.feature.id)
      .environment.id.eq(envId).findList().map { it.feature.id }.toSet()
    val missing = QDbApplicationFeature().parentApplication.id.eq(env.parentApplication.id).whenArchived.isNull
      .findList().filter { !withValues.contains(it.id) }

    if (missing.isEmpty()) return 0

    val orgId = env.parentApplication.portfolio.organization.id
    val superuser = if (blame.containsKey(orgId)) blame[orgId] else try {
      internalPersonApi.findSuperUserToBlame(orgId)
    } catch (e: Exception) {
      null
    }.also { blame[orgId] = it }
    // an organisation without a superuser: the person who made the application will do (it always has one)
    val person = superuser ?: env.parentApplication.whoCreated

    missing.forEach { feature ->
      internalFeatureApi.saveFeatureValue(DbFeatureValue(person, false, feature, env, null).also { it.retired = false })
    }

    // a new version, so Edge takes the environment as published with its new values
    env.markAsDirty()
    env.save()

    // one no longer published (or in an archived organisation) has its values made, but stays out of the caches
    if (env.whenUnpublished == null && env.parentApplication.portfolio.organization.whenArchived == null) {
      cacheSource.updateEnvironment(env, PublishAction.UPDATE)
    }

    return missing.size
  }

  companion object {
    private const val PROGRESS_EVERY = 100
  }
}
