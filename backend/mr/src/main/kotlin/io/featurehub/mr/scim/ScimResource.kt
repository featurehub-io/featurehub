package io.featurehub.mr.scim

import jakarta.persistence.PersistenceException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.BooleanNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.unboundid.scim2.common.exceptions.BadRequestException
import com.unboundid.scim2.common.exceptions.ScimException
import com.unboundid.scim2.common.messages.ListResponse
import com.unboundid.scim2.common.messages.PatchOpType
import com.unboundid.scim2.common.messages.PatchOperation
import com.unboundid.scim2.common.types.AuthenticationScheme
import com.unboundid.scim2.common.types.BulkConfig
import com.unboundid.scim2.common.types.ChangePasswordConfig
import com.unboundid.scim2.common.types.ETagConfig
import com.unboundid.scim2.common.types.Email
import com.unboundid.scim2.common.types.GroupResource
import com.unboundid.scim2.common.types.FilterConfig
import com.unboundid.scim2.common.types.Meta
import com.unboundid.scim2.common.types.Name
import com.unboundid.scim2.common.types.PatchConfig
import com.unboundid.scim2.common.types.ResourceTypeResource
import com.unboundid.scim2.common.types.ServiceProviderConfigResource
import com.unboundid.scim2.common.types.SortConfig
import com.unboundid.scim2.common.types.UserResource
import com.unboundid.scim2.common.utils.JsonUtils
import com.unboundid.scim2.common.utils.SchemaUtils
import io.featurehub.db.api.ScimPerson
import io.featurehub.db.api.ScimPersonChange
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.ScimUserApi
import io.featurehub.mr.api.ScimEndpoint
import jakarta.inject.Inject
import jakarta.ws.rs.DELETE
import jakarta.ws.rs.GET
import jakarta.ws.rs.HeaderParam
import jakarta.ws.rs.PATCH
import jakarta.ws.rs.POST
import jakarta.ws.rs.PUT
import jakarta.ws.rs.Path
import jakarta.ws.rs.PathParam
import jakarta.ws.rs.QueryParam
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.net.URI
import java.time.Instant
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.UUID

/**
 * SCIM 2.0 (RFC 7643, RFC 7644) Users, for an identity provider to create, change, deactivate and remove the people
 * who may sign in. Every call needs one of the organisation's SCIM tokens, and SCIM turned on (see
 * TokenAuthenticator); the answers are `application/scim+json`.
 *
 * - `userName` is the person's email address, and is what FeatureHub identifies them by.
 * - Deleting a person deactivates them and takes them out of every group, but keeps them, inactive, as FeatureHub
 *   keeps who changed what. They are still returned (with `active: false`), so an identity provider can activate them
 *   again, and creating them again activates them.
 * - Filters: `eq` on userName, externalId and displayName, with `and` and `or` (see [ScimFilters]).
 * - Groups are in [ScimGroupResource].
 */
@Path("/scim/v2")
class ScimResource @Inject constructor(
  private val users: ScimUserApi,
  private val tokens: ScimTokenApi,
) {
  companion object {
    private const val DATABASE_RETRY_SECONDS = 5L
    private val log: Logger = LoggerFactory.getLogger(ScimResource::class.java)

    const val MAX_BODY_BYTES = 64 * 1024

    /**
     * A change the database couldn't make just now, such as one of two that arrived together and deadlocked, or a
     * failure Ebean wraps (SQL, the connection pool): the identity provider tries it again shortly, as it does for a
     * 503, rather than taking a 500 as the change failing for good
     */
    @JvmStatic
    fun unavailable(e: PersistenceException): Response {
      log.error("SCIM: the database failed, answering 503", e)
      return ScimErrors.response(503, "please try again shortly", retryAfterSeconds = DATABASE_RETRY_SECONDS)
    }
    const val MAX_COUNT = 100
    const val MAX_PATCH_OPERATIONS = 50
    /** how often a change sent without If-Match is made, when the person keeps changing after it was read */
    const val VERSION_TRIES = 3
    /**
     * the User attributes a PATCH can change, in lower case: a PATCH of any other is ignored. `emails` isn't one: the
     * email is the userName, and a filtered `emails` path that matched nothing would refuse the whole PATCH
     */
    private val KEPT_ATTRIBUTES = setOf("username", "displayname", "name", "active", "externalid")

    private val versionTag = Regex("^(?:W/)?\"(\\d+)\"$")

    /** the version an If-Match header asks for: null for none or `*`, or a 412 if it can't be this resource's */
    @JvmStatic
    fun expectedVersion(ifMatch: String?): Long? {
      val header = ifMatch?.trim()
      if (header.isNullOrEmpty() || header == "*") return null
      return versionTag.matchEntire(header)?.groupValues?.get(1)?.toLongOrNull()
        ?: throw ScimUserApi.VersionMismatchException()
    }

    @JvmStatic
    fun etag(version: Long) = "W/\"$version\""

    /**
     * What a SCIM body says about a person: userName is their email; active is true unless it says otherwise.
     *
     * @param nameFrom for a PATCH: only the name attributes it sets. The body is [current] with the PATCH applied, and
     * its displayName and name.formatted start as the person's name, so they can't tell what the PATCH gave from what
     * was there. With none set, the name stays as it is
     */
    @JvmStatic
    @JvmOverloads
    fun change(node: JsonNode, current: ScimPerson? = null, nameFrom: JsonNode? = null): ScimPersonChange {
      val userName = text(node, "userName")
      val primaryEmail = primaryEmail(node)

      // userName alone decides: identity providers often send a primary email that differs from it (Entra ID's mail
      // beside its userPrincipalName), and letting that win would swap the email on every other sync, so a search by
      // userName would miss the person. The primary email is only used for someone new sent without a userName
      val email = userName ?: current?.email ?: primaryEmail
        ?: throw BadRequestException("userName is required", BadRequestException.INVALID_VALUE)

      // one stable order, whichever attributes are given: displayName, name.formatted, then the parts of the name
      val name = if (nameFrom != null) nameIn(nameFrom) ?: current?.name else nameIn(node)

      // a new person is active unless it says otherwise; a replaced one stays as it is, so a PUT that only changes a
      // name doesn't reactivate someone deactivated
      return ScimPersonChange(email, name, text(node, "externalId"), active(field(node, "active"), current?.active ?: true))
    }

    private fun nameIn(node: JsonNode): String? {
      val nameNode = field(node, "name")
      return listOfNotNull(
        text(node, "displayName"),
        nameNode?.let { text(it, "formatted") },
        nameNode?.let { listOfNotNull(text(it, "givenName"), text(it, "familyName")).joinToString(" ") }
          ?.ifBlank { null },
      ).firstOrNull()
    }

    /** [missing] unless it says: some identity providers send the strings "True" and "False" */
    private fun active(value: JsonNode?, missing: Boolean): Boolean = when {
      value == null || value.isNull -> missing
      value.isBoolean -> value.booleanValue()
      value.isTextual && value.textValue().equals("false", ignoreCase = true) -> false
      value.isTextual && value.textValue().equals("true", ignoreCase = true) -> true
      else -> throw BadRequestException("active must be true or false", BadRequestException.INVALID_VALUE)
    }

    /** attribute names are case insensitive in SCIM */
    @JvmStatic
    internal fun field(node: JsonNode, name: String): JsonNode? {
      node.get(name)?.let { return it }
      val fields = node.fieldNames()
      while (fields.hasNext()) {
        val field = fields.next()
        if (field.equals(name, ignoreCase = true)) return node.get(field)
      }
      return null
    }

    /**
     * A paging number from the query. Taken as text, so one that isn't a number is a SCIM 400 the identity provider
     * understands, rather than the plain 404 JAX-RS gives a parameter it can't convert. Beyond an Int is the most an
     * Int can be, as paging only goes so far.
     */
    @JvmStatic
    fun number(value: String?, name: String): Int? {
      if (value.isNullOrBlank()) return null
      val parsed = value.trim().toBigIntegerOrNull()
        ?: throw BadRequestException.invalidValue("$name must be a whole number")
      return parsed.coerceIn(Int.MIN_VALUE.toBigInteger(), Int.MAX_VALUE.toBigInteger()).toInt()
    }

    @JvmStatic
    internal fun text(node: JsonNode, name: String): String? =
      field(node, name)?.takeIf { it.isTextual }?.textValue()?.trim()?.ifEmpty { null }

    private fun primaryEmail(node: JsonNode): String? {
      val emails = field(node, "emails")?.takeIf { it.isArray } ?: return null
      val all = emails.toList()
      val chosen = all.firstOrNull { field(it, "primary")?.let { p -> p.asBoolean() } == true } ?: all.firstOrNull()
      return chosen?.let { text(it, "value") }
    }

    @JvmStatic
    internal fun calendar(instant: Instant?): Calendar? = instant?.let {
      GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = it.toEpochMilli() }
    }
  }

  // ---- Users

  @GET
  @Path("/Users")
  @ScimEndpoint
  fun findUsers(
    @QueryParam("filter") filter: String?,
    @QueryParam("startIndex") startIndex: String?,
    @QueryParam("count") count: String?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val query = ScimFilters.parse(filter)
    // RFC 7644 3.4.2.4: below 1 is 1, a negative count is 0; and we return at most MAX_COUNT
    val start = (number(startIndex, "startIndex") ?: 1).coerceAtLeast(1)
    val size = (number(count, "count") ?: MAX_COUNT).coerceIn(0, MAX_COUNT)
    val found = users.find(query, start, size)
    val resources = found.people.map { toUser(it) }
    ok(ListResponse(found.total, resources, start, resources.size))
  }

  @GET
  @Path("/Users/{id}")
  @ScimEndpoint
  fun getUser(@PathParam("id") id: String, @Context securityContext: SecurityContext): Response = scim {
    val person = uuid(id)?.let { users.get(it) } ?: return@scim notFound()
    withTag(Response.ok(json(toUser(person))), person).build()
  }

  @POST
  @Path("/Users")
  @ScimEndpoint
  fun createUser(body: InputStream?, @Context securityContext: SecurityContext): Response = scim {
    val person = users.create(change(read(body)))
    log.info("scim: created person {}", person.id)
    withTag(Response.created(location(person)).entity(json(toUser(person))), person).build()
  }

  @PUT
  @Path("/Users/{id}")
  @ScimEndpoint
  fun replaceUser(
    @PathParam("id") id: String,
    @HeaderParam(HttpHeaders.IF_MATCH) ifMatch: String?,
    body: InputStream?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val personId = uuid(id) ?: return@scim notFound()
    val version = expectedVersion(ifMatch)
    val node = read(body)
    val person = replaceAt(personId, version) { current -> change(node, current) } ?: return@scim notFound()
    withTag(Response.ok(json(toUser(person))), person).build()
  }

  @PATCH
  @Path("/Users/{id}")
  @ScimEndpoint
  fun patchUser(
    @PathParam("id") id: String,
    @HeaderParam(HttpHeaders.IF_MATCH) ifMatch: String?,
    body: InputStream?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val personId = uuid(id) ?: return@scim notFound()
    val version = expectedVersion(ifMatch)
    val request = read(body)
    // attributes FeatureHub doesn't keep (phone numbers, addresses, the enterprise extension...) are left out: a
    // filtered path into one of them has nothing to apply to, and would refuse the rest of the PATCH with it
    val operations = operations(request).filter { kept(it) }

    val person = replaceAt(personId, version) { current ->
      val resource = JsonUtils.valueToNode<ObjectNode>(toUser(current))
      // the same PATCH applied with no name to start from, so what it says about the name is all that is there
      val nameGiven = resource.deepCopy().apply {
        remove("displayName")
        remove("name")
      }
      operations.forEach { op ->
        op.apply(resource)
        // removing a part of the name that isn't there is nothing to say about the name
        try {
          op.apply(nameGiven)
        } catch (e: ScimException) {
        }
      }

      ignorePartOfAName(nameGiven)
      change(resource, current, nameFrom = nameGiven)
    } ?: return@scim notFound()
    withTag(Response.ok(json(toUser(person))), person).build()
  }

  @DELETE
  @Path("/Users/{id}")
  @ScimEndpoint
  fun deleteUser(
    @PathParam("id") id: String,
    @HeaderParam(HttpHeaders.IF_MATCH) ifMatch: String?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val personId = uuid(id) ?: return@scim notFound()
    if (!users.delete(personId, expectedVersion(ifMatch))) return@scim notFound()
    Response.noContent().build()
  }

  // ---- discovery (RFC 7644 section 4)

  @GET
  @Path("/ServiceProviderConfig")
  @ScimEndpoint
  fun serviceProviderConfig(@Context securityContext: SecurityContext): Response = scim {
    ok(
      ServiceProviderConfigResource(
        null,
        PatchConfig(true),
        BulkConfig(false, 0, 0),
        FilterConfig(true, MAX_COUNT),
        ChangePasswordConfig(false),
        SortConfig(false),
        ETagConfig(true),
        listOf(AuthenticationScheme.createOAuth2BearerToken(true))
      )
    )
  }

  @GET
  @Path("/ResourceTypes")
  @ScimEndpoint
  fun resourceTypes(@Context securityContext: SecurityContext): Response = scim {
    ok(ListResponse(listOf(userResourceType(), groupResourceType())))
  }

  @GET
  @Path("/ResourceTypes/{name}")
  @ScimEndpoint
  fun resourceType(@PathParam("name") name: String, @Context securityContext: SecurityContext): Response = scim {
    when (name) {
      "User" -> ok(userResourceType())
      "Group" -> ok(groupResourceType())
      else -> notFound()
    }
  }

  @GET
  @Path("/Schemas")
  @ScimEndpoint
  fun schemas(@Context securityContext: SecurityContext): Response = scim {
    ok(ListResponse(listOf(SchemaUtils.getSchema(UserResource::class.java), SchemaUtils.getSchema(GroupResource::class.java))))
  }

  @GET
  @Path("/Schemas/{id}")
  @ScimEndpoint
  fun schema(@PathParam("id") id: String, @Context securityContext: SecurityContext): Response = scim {
    when (id) {
      ScimFilters.USER_SCHEMA -> ok(SchemaUtils.getSchema(UserResource::class.java))
      ScimFilters.GROUP_SCHEMA -> ok(SchemaUtils.getSchema(GroupResource::class.java))
      else -> notFound()
    }
  }

  private fun userResourceType() =
    ResourceTypeResource("User", "User", URI("/Users"), URI(ScimFilters.USER_SCHEMA))

  private fun groupResourceType() =
    ResourceTypeResource("Group", "Group", URI("/Groups"), URI(ScimFilters.GROUP_SCHEMA))

  // ---- helpers

  /** runs a call, turning what it throws into the SCIM error an identity provider understands */
  private fun scim(call: () -> Response): Response {
    return try {
      call()
    } catch (e: ScimException) {
      ScimErrors.response(e)
    } catch (e: ScimUserApi.ConflictException) {
      ScimErrors.response(409, e.message ?: "already exists", BadRequestException.UNIQUENESS)
    } catch (e: ScimUserApi.InvalidException) {
      ScimErrors.response(400, e.message ?: "invalid", BadRequestException.INVALID_VALUE)
    } catch (e: ScimUserApi.SeatCapException) {
      ScimErrors.response(403, "the organisation has used all ${e.cap} of its seats")
    } catch (e: ScimUserApi.VersionMismatchException) {
      ScimErrors.response(412, "the person has changed since this version")
    } catch (e: ScimUserApi.NotAllowedException) {
      ScimErrors.response(400, e.message ?: "this change isn't allowed", BadRequestException.MUTABILITY)
    } catch (e: ScimUserApi.UnavailableException) {
      ScimErrors.response(503, e.message ?: "please try again shortly", retryAfterSeconds = e.retryAfterSeconds)
    } catch (e: PersistenceException) {
      unavailable(e)
    }
  }

  private fun notFound() = ScimSupport.notFound()

  /**
   * The person as they are now, which a change is made to and checked against: a version the identity provider names
   * must be this one (or a 412), and the replace is made at the version read, so a change that came in between is
   * refused rather than overwritten.
   */
  private fun readAt(personId: UUID, version: Long?): ScimPerson? {
    val current = users.get(personId) ?: return null
    if (version != null && version != current.version) throw ScimUserApi.VersionMismatchException()
    return current
  }

  private fun uuid(id: String): UUID? = ScimSupport.uuid(id)

  /**
   * Makes the change [make] gives for the person as they are now, at the version read. With If-Match, a change that
   * came in between is a 412, as the identity provider asked for. Without one it asked for no precondition, so the
   * change is made again on the person as they are then, up to [VERSION_TRIES] times, before it is a 412.
   */
  private fun replaceAt(personId: UUID, version: Long?, make: (ScimPerson) -> ScimPersonChange): ScimPerson? {
    var tries = if (version == null) VERSION_TRIES else 1
    while (true) {
      val current = readAt(personId, version) ?: return null
      try {
        return users.replace(personId, make(current), current.version)
      } catch (e: ScimUserApi.VersionMismatchException) {
        if (--tries <= 0) throw e
        log.debug("scim: person {} changed after it was read, making the change again", personId)
      }
    }
  }

  /** whether a PATCH operation is about an attribute FeatureHub keeps (the core User schema's [KEPT_ATTRIBUTES]) */
  private fun kept(op: PatchOperation): Boolean {
    val path = op.path
    if (path.size() == 0) return true
    val urn = path.schemaUrn
    if (urn != null && !urn.equals(ScimFilters.USER_SCHEMA, ignoreCase = true)) return logIgnored(op)
    return path.getElement(0).attribute.lowercase() in KEPT_ATTRIBUTES || logIgnored(op)
  }

  private fun logIgnored(op: PatchOperation): Boolean {
    log.debug("scim: ignoring a PATCH of {}, which FeatureHub doesn't keep", op.path)
    return false
  }

  /**
   * A name is kept whole, so a PATCH of only name.givenName or only name.familyName (as Entra ID sends when one of
   * them changes) can't be applied: that part is ignored and the name stays as it is. The rest of the PATCH still
   * applies, so it never stops a deactivation sent with it.
   */
  private fun ignorePartOfAName(nameGiven: ObjectNode) {
    // only values that can be a name count, as in nameIn: a blank formatted name doesn't make a lone givenName whole
    if (text(nameGiven, "displayName") != null) return
    val name = field(nameGiven, "name") ?: return
    if (text(name, "formatted") != null) return
    if ((text(name, "givenName") != null) != (text(name, "familyName") != null)) {
      log.debug("scim: a PATCH gave only part of a name, which is kept whole: the name is left as it is")
      nameGiven.remove(nameGiven.fieldNames().asSequence().first { it.equals("name", ignoreCase = true) })
    }
  }

  private fun read(body: InputStream?): ObjectNode = ScimSupport.read(body)

  /**
   * The operations of a PatchOp request. `op` is taken in any case, as Entra ID sends "Replace"; an operation with no
   * path has each of its value's attributes applied as a path of its own (they may be paths like "name.givenName");
   * and a string "True" or "False" for active is taken as the boolean.
   */
  private fun operations(request: ObjectNode): List<PatchOperation> {
    val ops = field(request, "Operations")?.takeIf { it.isArray }
      ?: throw BadRequestException.invalidSyntax("a PatchOp request needs Operations")
    if (ops.size() > MAX_PATCH_OPERATIONS) {
      throw BadRequestException("at most $MAX_PATCH_OPERATIONS operations are allowed", BadRequestException.TOO_MANY)
    }

    return ops.flatMap { op ->
      val type = try {
        PatchOpType.valueOf(text(op, "op")?.uppercase() ?: "")
      } catch (e: IllegalArgumentException) {
        throw BadRequestException.invalidSyntax("op must be add, replace or remove")
      }
      val path = text(op, "path")
      val value = field(op, "value")

      if (path == null) {
        if (type == PatchOpType.REMOVE) throw BadRequestException("remove needs a path", BadRequestException.NO_TARGET)
        if (value !is ObjectNode) throw BadRequestException.invalidSyntax("an operation with no path needs an object")
        value.properties().map { (key, v) -> patch(type, key, v) }
      } else {
        listOf(patch(type, path, value))
      }
    }
  }

  /** an add or replace needs a value: without one the SDK would fail it as an error, not a 400 */
  private fun patch(type: PatchOpType, path: String, value: JsonNode?): PatchOperation {
    if (type != PatchOpType.REMOVE && (value == null || value.isNull)) {
      throw BadRequestException.invalidValue("$path: ${type.name.lowercase()} needs a value")
    }
    return PatchOperation.create(type, path, value?.let { normalised(path, it) })
  }

  private fun normalised(path: String, value: JsonNode): JsonNode {
    if (path.equals("active", ignoreCase = true) && value.isTextual) {
      return BooleanNode.valueOf(active(value, true))
    }
    if (value is ObjectNode) {
      val copy = value.deepCopy()
      field(copy, "active")?.takeIf { it.isTextual }?.let { a ->
        copy.fieldNames().asSequence().toList().filter { it.equals("active", ignoreCase = true) }
          .forEach { copy.set<JsonNode>(it, BooleanNode.valueOf(active(a, true))) }
      }
      return copy
    }
    return value
  }

  private fun location(person: ScimPerson): URI = URI("${tokens.baseUrl()}/Users/${person.id}")

  private fun toUser(person: ScimPerson): UserResource {
    val user = UserResource()
    user.id = person.id.toString()
    user.externalId = person.externalId
    user.setUserName(person.email)
    user.setDisplayName(person.name)
    person.name?.let { user.setName(Name().setFormatted(it)) }
    user.setActive(person.active)
    user.setEmails(listOf(Email().setValue(person.email).setType("work").setPrimary(true)))
    user.meta = Meta()
      .setResourceType("User")
      .setCreated(calendar(person.whenCreated))
      .setLastModified(calendar(person.whenUpdated))
      .setLocation(location(person))
      .setVersion(etag(person.version))
    return user
  }

  private fun withTag(builder: Response.ResponseBuilder, person: ScimPerson) =
    builder.type(SCIM_JSON).header(HttpHeaders.ETAG, etag(person.version))

  private fun json(value: Any): String = ScimSupport.json(value)

  private fun ok(value: Any): Response = ScimSupport.ok(value)
}
