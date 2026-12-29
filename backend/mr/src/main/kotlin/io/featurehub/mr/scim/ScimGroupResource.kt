package io.featurehub.mr.scim

import jakarta.persistence.PersistenceException
import io.featurehub.db.api.ScimGroupPatch
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.unboundid.scim2.common.exceptions.BadRequestException
import com.unboundid.scim2.common.exceptions.ScimException
import com.unboundid.scim2.common.filters.Filter
import com.unboundid.scim2.common.filters.FilterType
import com.unboundid.scim2.common.messages.ListResponse
import com.unboundid.scim2.common.types.GroupResource
import com.unboundid.scim2.common.types.Member
import com.unboundid.scim2.common.types.Meta
import io.featurehub.db.api.ScimGroup
import io.featurehub.db.api.ScimGroupApi
import io.featurehub.db.api.ScimMemberChanges
import io.featurehub.db.api.ScimTokenApi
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
import java.io.InputStream
import java.net.URI
import java.util.UUID

/**
 * SCIM 2.0 Groups: the identity provider's groups ("directory groups") and who is in them. A directory group gives no
 * access by itself: a superuser maps it to FeatureHub groups, and its members are in those for as long as they are in
 * it. Members must be people SCIM manages (see ScimResource). `excludedAttributes=members` leaves the members out,
 * which identity providers ask for with large groups.
 */
@Path("/scim/v2/Groups")
class ScimGroupResource @Inject constructor(
  private val groups: ScimGroupApi,
  private val tokens: ScimTokenApi,
) {
  companion object {
    const val MAX_PATCH_OPERATIONS = ScimResource.MAX_PATCH_OPERATIONS

    /**
     * A group's members are listed in its body: room for [ScimGroupApi.MAX_MEMBERS_PER_CHANGE] of them, each with its
     * display name and reference, where /Users' 64 KiB would turn away a PUT of about 1,200
     */
    const val MAX_GROUP_BODY_BYTES = ScimGroupApi.MAX_MEMBERS_PER_CHANGE * 200

    /** whether to include members: not when they are excluded, or when other attributes are asked for alone */
    @JvmStatic
    fun withMembers(attributes: String?, excludedAttributes: String?): Boolean {
      fun names(list: String?) = list?.split(",")?.map { it.trim().lowercase().substringAfterLast(':') }
      // only members itself leaves them out: excluding a sub-attribute (members.display) leaves out that part of each
      // member (RFC 7644 3.10), not the members
      if (names(excludedAttributes)?.contains("members") == true) return false
      // asking for a sub-attribute (members.value) asks for the members
      val asked = names(attributes)?.map { it.substringBefore('.') } ?: return true
      return asked.contains("members")
    }

    /** whether to give each member's display name: not when `members.display` is excluded (RFC 7644 3.10) */
    @JvmStatic
    fun withMemberDisplay(excludedAttributes: String?): Boolean =
      excludedAttributes?.split(",")?.none { it.trim().lowercase().substringAfterLast(':') == "members.display" } ?: true

    /** the member ids in a SCIM members value: an array of {"value": id}, or one such object */
    @JvmStatic
    fun memberIds(value: JsonNode?): Set<UUID> {
      if (value == null || value.isNull) return setOf()
      val items = if (value.isArray) value.toList() else listOf(value)
      return items.map { item ->
        val id = (if (item.isObject) ScimResource.text(item, "value") else item.takeIf { it.isTextual }?.textValue())
          ?: throw BadRequestException("each member needs a value", BadRequestException.INVALID_VALUE)
        ScimSupport.uuid(id) ?: throw BadRequestException("$id is not a member id", BadRequestException.INVALID_VALUE)
      }.toSet()
    }

    /** the ids a path such as `members[value eq "x"]` (or `... or value eq "y"`) names */
    @JvmStatic
    fun filteredMemberIds(filter: Filter): Set<UUID> = when (filter.filterType) {
      FilterType.OR -> filter.combinedFilters.flatMap { filteredMemberIds(it) }.toSet()
      FilterType.EQUAL -> {
        if (!filter.attributePath.toString().equals("value", ignoreCase = true) || filter.comparisonValue?.isTextual != true) {
          throw BadRequestException("members can only be chosen by value eq", BadRequestException.INVALID_PATH)
        }
        setOfNotNull(ScimSupport.uuid(filter.comparisonValue.textValue()))
      }
      else -> throw BadRequestException("members can only be chosen by value eq", BadRequestException.INVALID_PATH)
    }
  }

  @GET
  @ScimEndpoint
  fun findGroups(
    @QueryParam("filter") filter: String?,
    @QueryParam("startIndex") startIndex: String?,
    @QueryParam("count") count: String?,
    @QueryParam("attributes") attributes: String?,
    @QueryParam("excludedAttributes") excludedAttributes: String?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val query = ScimFilters.parse(filter, ScimFilters.GROUP_ATTRIBUTES, ScimFilters.GROUP_SCHEMA)
    val start = (ScimResource.number(startIndex, "startIndex") ?: 1).coerceAtLeast(1)
    val size = (ScimResource.number(count, "count") ?: ScimResource.MAX_COUNT).coerceIn(0, ScimResource.MAX_COUNT)
    val found = groups.find(query, start, size, withMembers(attributes, excludedAttributes))
    val resources = found.groups.map { toGroup(it, withMemberDisplay(excludedAttributes)) }
    ScimSupport.ok(ListResponse(found.total, resources, start, resources.size))
  }

  @GET
  @Path("/{id}")
  @ScimEndpoint
  fun getGroup(
    @PathParam("id") id: String,
    @QueryParam("attributes") attributes: String?,
    @QueryParam("excludedAttributes") excludedAttributes: String?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val group = ScimSupport.uuid(id)?.let { groups.get(it, withMembers(attributes, excludedAttributes)) }
      ?: return@scim ScimSupport.notFound()
    tagged(Response.ok(ScimSupport.json(toGroup(group, withMemberDisplay(excludedAttributes)))), group).build()
  }

  @POST
  @ScimEndpoint
  fun createGroup(body: InputStream?, @Context securityContext: SecurityContext): Response = scim {
    val node = ScimSupport.read(body, MAX_GROUP_BODY_BYTES)
    val group = groups.create(displayName(node), ScimResource.text(node, "externalId"),
      memberIds(ScimResource.field(node, "members")))
    tagged(Response.created(location(group)).entity(ScimSupport.json(toGroup(group))), group).build()
  }

  @PUT
  @Path("/{id}")
  @ScimEndpoint
  fun replaceGroup(
    @PathParam("id") id: String,
    @HeaderParam(HttpHeaders.IF_MATCH) ifMatch: String?,
    body: InputStream?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val groupId = ScimSupport.uuid(id) ?: return@scim ScimSupport.notFound()
    val version = ScimResource.expectedVersion(ifMatch)
    val node = ScimSupport.read(body, MAX_GROUP_BODY_BYTES)
    val group = groups.replace(groupId, displayName(node), ScimResource.text(node, "externalId"),
      memberIds(ScimResource.field(node, "members")), version) ?: return@scim ScimSupport.notFound()
    tagged(Response.ok(ScimSupport.json(toGroup(group))), group).build()
  }

  /**
   * Members are added and removed without reading the whole group (Entra ID and Okta send a few at a time to groups
   * that may be large), so the answer is 204 with the new ETag rather than the group.
   */
  @PATCH
  @Path("/{id}")
  @ScimEndpoint
  fun patchGroup(
    @PathParam("id") id: String,
    @HeaderParam(HttpHeaders.IF_MATCH) ifMatch: String?,
    body: InputStream?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val groupId = ScimSupport.uuid(id) ?: return@scim ScimSupport.notFound()
    val version = ScimResource.expectedVersion(ifMatch)
    val request = ScimSupport.read(body, MAX_GROUP_BODY_BYTES)

    // only what the operations change: the rest is kept as the group has it when the change is made, so with no
    // If-Match, PATCHes of the same group (such as members added and removed) don't refuse each other
    val change = PatchState()
    val ops = ScimResource.field(request, "Operations")?.takeIf { it.isArray }
      ?: throw BadRequestException.invalidSyntax("a PatchOp request needs Operations")
    if (ops.size() > MAX_PATCH_OPERATIONS) {
      throw BadRequestException("at most $MAX_PATCH_OPERATIONS operations are allowed", BadRequestException.TOO_MANY)
    }
    ops.forEach { change.apply(it) }

    val group = groups.patch(groupId, change.patch(), version) ?: return@scim ScimSupport.notFound()
    Response.noContent().header(HttpHeaders.ETAG, ScimResource.etag(group.version)).build()
  }

  @DELETE
  @Path("/{id}")
  @ScimEndpoint
  fun deleteGroup(
    @PathParam("id") id: String,
    @HeaderParam(HttpHeaders.IF_MATCH) ifMatch: String?,
    @Context securityContext: SecurityContext
  ): Response = scim {
    val groupId = ScimSupport.uuid(id) ?: return@scim ScimSupport.notFound()
    if (!groups.delete(groupId, ScimResource.expectedVersion(ifMatch))) return@scim ScimSupport.notFound()
    Response.noContent().build()
  }

  /** a PATCH's operations applied in order: the name, externalId, and the member changes */
  private class PatchState {
    /** the attributes of a group a path may name */
    private val known = listOf("members", "displayName", "externalId")

    private var displayName: String? = null
    private var externalId: String? = null
    private var setsExternalId = false
    private var replace: MutableSet<UUID>? = null
    private val add = mutableSetOf<UUID>()
    private val remove = mutableSetOf<UUID>()

    fun patch() = ScimGroupPatch(displayName, externalId, setsExternalId, ScimMemberChanges(replace, add, remove))

    private fun externalId(value: String?) {
      externalId = value
      setsExternalId = true
    }

    private fun addMembers(ids: Set<UUID>) {
      remove.removeAll(ids)
      replace?.addAll(ids) ?: add.addAll(ids)
    }

    private fun removeMembers(ids: Set<UUID>) {
      add.removeAll(ids)
      replace?.removeAll(ids) ?: remove.addAll(ids)
    }

    private fun replaceMembers(ids: Set<UUID>) {
      add.clear()
      remove.clear()
      replace = ids.toMutableSet()
    }

    fun apply(op: JsonNode) {
      val type = ScimResource.text(op, "op")?.lowercase()
      val path = ScimResource.text(op, "path")
      val value = ScimResource.field(op, "value")

      if (path == null) {
        if (type == "remove") throw BadRequestException("remove needs a path", BadRequestException.NO_TARGET)
        if (type != "add" && type != "replace") throw BadRequestException.invalidSyntax("op must be add, replace or remove")
        if (value !is ObjectNode) throw BadRequestException.invalidSyntax("an operation with no path needs an object")
        value.properties().forEach { (key, v) -> attribute(type, key, v) }
        return
      }

      val parsed = try {
        com.unboundid.scim2.common.Path.fromString(path)
      } catch (e: ScimException) {
        throw BadRequestException("$path is not a path", BadRequestException.INVALID_PATH)
      }
      // one attribute of a group, with or without its schema (urn:...:core:2.0:Group:members): anything else, such as a
      // sub-attribute or another schema's attribute, is refused rather than ignored, so a change is never lost unseen
      val schema = parsed.schemaUrn
      val element = if (parsed.size() == 1 && (schema == null || schema.equals(ScimFilters.GROUP_SCHEMA, ignoreCase = true)))
        parsed.getElement(0) else null
      if (element != null && element.attribute.equals("members", ignoreCase = true) && element.valueFilter != null) {
        if (type != "remove") throw BadRequestException("only remove may choose members by filter", BadRequestException.INVALID_PATH)
        removeMembers(filteredMemberIds(element.valueFilter))
        return
      }
      val name = element?.attribute?.takeIf { attr -> known.any { it.equals(attr, ignoreCase = true) } }
        ?: throw BadRequestException("$path isn't an attribute of a group FeatureHub keeps", BadRequestException.INVALID_PATH)

      when (type) {
        "add", "replace" -> attribute(type, name, value)
        "remove" -> when {
          name.equals("members", ignoreCase = true) ->
            if (value == null || value.isNull) replaceMembers(setOf()) else removeMembers(memberIds(value))
          name.equals("externalId", ignoreCase = true) -> externalId(null)
          else -> throw BadRequestException("$path can't be removed", BadRequestException.MUTABILITY)
        }
        else -> throw BadRequestException.invalidSyntax("op must be add, replace or remove")
      }
    }

    private fun attribute(type: String, name: String, value: JsonNode?) {
      when {
        name.equals("members", ignoreCase = true) ->
          if (type == "add") addMembers(memberIds(value)) else replaceMembers(memberIds(value))
        name.equals("displayName", ignoreCase = true) ->
          displayName = value?.takeIf { it.isTextual }?.textValue()
            ?: throw BadRequestException("displayName must be a string", BadRequestException.INVALID_VALUE)
        name.equals("externalId", ignoreCase = true) -> externalId(value?.takeIf { it.isTextual }?.textValue())
        // anything else (such as the schemas, or an id that doesn't change) isn't kept
      }
    }
  }

  private fun displayName(node: JsonNode): String =
    ScimResource.text(node, "displayName")
      ?: throw BadRequestException("displayName is required", BadRequestException.INVALID_VALUE)

  private fun scim(call: () -> Response): Response {
    return try {
      call()
    } catch (e: ScimException) {
      ScimErrors.response(e)
    } catch (e: ScimGroupApi.ConflictException) {
      ScimErrors.response(409, e.message ?: "already exists", BadRequestException.UNIQUENESS)
    } catch (e: ScimGroupApi.InvalidException) {
      ScimErrors.response(400, e.message ?: "invalid", BadRequestException.INVALID_VALUE)
    } catch (e: ScimGroupApi.UnknownMemberException) {
      ScimErrors.response(400, e.message ?: "unknown members", BadRequestException.INVALID_VALUE)
    } catch (e: ScimGroupApi.VersionMismatchException) {
      ScimErrors.response(412, "the group has changed since this version")
    } catch (e: io.featurehub.db.api.ScimUserApi.VersionMismatchException) {
      ScimErrors.response(412, "the group has changed since this version")
    } catch (e: PersistenceException) {
      ScimResource.unavailable(e)
    }
  }

  private fun location(group: ScimGroup): URI = URI("${tokens.baseUrl()}/Groups/${group.id}")

  private fun toGroup(group: ScimGroup, withDisplay: Boolean = true): GroupResource {
    val resource = GroupResource()
    resource.id = group.id.toString()
    resource.externalId = group.externalId
    resource.setDisplayName(group.displayName)
    group.members?.let { members ->
      resource.setMembers(members.map {
        Member().setValue(it.id.toString()).setDisplay(if (withDisplay) it.display else null).setType("User")
          .setRef(URI("${tokens.baseUrl()}/Users/${it.id}"))
      })
    }
    resource.meta = Meta()
      .setResourceType("Group")
      .setCreated(ScimResource.calendar(group.whenCreated))
      .setLastModified(ScimResource.calendar(group.whenUpdated))
      .setLocation(location(group))
      .setVersion(ScimResource.etag(group.version))
    return resource
  }

  private fun tagged(builder: Response.ResponseBuilder, group: ScimGroup) =
    builder.type(SCIM_JSON).header(HttpHeaders.ETAG, ScimResource.etag(group.version))
}
