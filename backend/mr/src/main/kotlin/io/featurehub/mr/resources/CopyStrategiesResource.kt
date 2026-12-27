package io.featurehub.mr.resources

import io.featurehub.db.api.CopyStrategiesApi
import io.featurehub.mr.api.CopyStrategiesServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.CopiedStrategies
import io.featurehub.mr.model.CopyStrategies
import io.featurehub.mr.model.CopyStrategiesRefusal
import jakarta.inject.Inject
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import java.util.UUID

/** Who may do what is for [CopyStrategiesApi] to say: this says it in HTTP. */
class CopyStrategiesResource @Inject constructor(
  private val authManager: AuthManagerService,
  private val api: CopyStrategiesApi,
) : CopyStrategiesServiceDelegate {
  override fun copyStrategies(eid: UUID, copyStrategies: CopyStrategies, securityContext: SecurityContext): CopiedStrategies =
    try {
      api.copy(eid, copyStrategies, authManager.who(securityContext)) ?: throw NotFoundException()
    } catch (e: CopyStrategiesApi.NotAllowed) {
      throw ForbiddenException(e.message)
    } catch (e: CopyStrategiesApi.Refused) {
      throw WebApplicationException(
        Response.status(if (e.invalid) Response.Status.BAD_REQUEST else Response.Status.CONFLICT)
          .type(MediaType.APPLICATION_JSON).entity(CopyStrategiesRefusal().reasons(e.reasons)).build()
      )
    }
}
