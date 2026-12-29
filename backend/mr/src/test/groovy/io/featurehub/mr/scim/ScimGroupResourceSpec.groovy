package io.featurehub.mr.scim

import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.db.api.ScimAttribute
import io.featurehub.db.api.ScimGroup
import io.featurehub.db.api.ScimGroupApi
import io.featurehub.db.api.ScimGroupMember
import io.featurehub.db.api.ScimGroups
import io.featurehub.db.api.ScimMemberChanges
import io.featurehub.db.api.ScimGroupPatch
import io.featurehub.db.api.ScimQuery
import io.featurehub.db.api.ScimTokenApi
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification
import spock.lang.Unroll

import java.nio.charset.StandardCharsets
import java.time.Instant

class ScimGroupResourceSpec extends Specification {
  ScimGroupApi groups
  ScimGroupResource resource
  SecurityContext sc
  ObjectMapper mapper = new ObjectMapper()

  static final String BASE = 'https://flags.omuandco.example/scim/v2'
  static final UUID LING = UUID.randomUUID()
  static final UUID ORM = UUID.randomUUID()

  def setup() {
    groups = Mock()
    ScimTokenApi tokens = Stub() {
      baseUrl() >> BASE
    }
    sc = Mock()
    resource = new ScimGroupResource(groups, tokens)
  }

  static InputStream body(String json) {
    return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))
  }

  Map json(Response response) {
    return mapper.readValue(response.entity as String, Map)
  }

  static ScimGroup bakers(List<ScimGroupMember> members = [new ScimGroupMember(LING, 'Lingling Kwong')], long version = 2) {
    return new ScimGroup(UUID.randomUUID(), 'Kwong Pastry Bakers', 'entra-bakers', version,
      Instant.parse('2026-12-01T00:00:00Z'), Instant.parse('2026-12-02T00:00:00Z'), members)
  }

  // ---- reading

  def "a group is returned with its members, its location and its version"() {
    given:
      def group = bakers()
      groups.get(group.id, true) >> group
    when:
      def response = resource.getGroup(group.id.toString(), null, null, sc)
      def body = json(response)
    then:
      response.status == 200
      response.getHeaderString('ETag') == 'W/"2"'
      body.schemas == ['urn:ietf:params:scim:schemas:core:2.0:Group']
      body.displayName == 'Kwong Pastry Bakers'
      body.externalId == 'entra-bakers'
      body.members == [[value: LING.toString(), display: 'Lingling Kwong', type: 'User', '$ref': "${BASE}/Users/${LING}".toString()]]
      body.meta.location == "${BASE}/Groups/${group.id}".toString()
  }

  def "members are left out when they are excluded, or when other attributes are asked for alone"() {
    expect:
      ScimGroupResource.withMembers(attributes, excluded) == members
    where:
      attributes                | excluded  || members
      null                      | null      || true
      null                      | 'members' || false
      null                      | 'urn:ietf:params:scim:schemas:core:2.0:Group:members' || false
      'displayName'             | null      || false
      'displayName,members'     | null      || true
      // a sub-attribute asks for, or leaves out, the members (RFC 7644 3.10)
      'members.value'           | null      || true
      'displayName,members.display' | null  || true
      null                      | 'members.value' || true
      null                      | 'members.display' || true
      null                      | 'displayName,members' || false
      'urn:ietf:params:scim:schemas:core:2.0:Group:members.value' | null || true
  }

  def "excluding members.display leaves each member's display name out, and keeps the members"() {
    given:
      def group = bakers()
      groups.get(group.id, true) >> group
      groups.find(null, 1, 100, true) >> new ScimGroups(1, [group])
    when:
      def one = json(resource.getGroup(group.id.toString(), null, excluded, sc))
      def found = json(resource.findGroups(null, null, null, null, excluded, sc))
    then:
      one.members == [[value: LING.toString(), type: 'User', '$ref': "${BASE}/Users/${LING}".toString()]]
      found.Resources[0].members == one.members
    where:
      excluded << ['members.display', 'externalId,urn:ietf:params:scim:schemas:core:2.0:Group:members.display']
  }

  def "groups are found by displayName or externalId, without members when the identity provider asks"() {
    when:
      def response = resource.findGroups('displayName eq "Kwong Pastry Bakers"', null, '500', null, 'members', sc)
    then:
      1 * groups.find(new ScimQuery.Eq(ScimAttribute.DISPLAY_NAME, 'Kwong Pastry Bakers'), 1, 100, false) >>
        new ScimGroups(1, [bakers(null)])
      json(response).totalResults == 1
      json(response).Resources[0].members == null
  }

  def "a filter on something groups don't have is refused: #filter"() {
    when:
      def response = resource.findGroups(filter, null, null, null, null, sc)
    then:
      response.status == 400
      json(response).scimType == 'invalidFilter'
      0 * groups.find(*_)
    where:
      filter << ['userName eq "ling"', 'members.value eq "x"', 'displayName co "bake"',
                 'urn:ietf:params:scim:schemas:core:2.0:User:displayName eq "x"']
  }

  // ---- creating and replacing

  def "a group is created with its members, answering 201 with where it is"() {
    given:
      def created = bakers()
    when:
      def response = resource.createGroup(body("""{"displayName": "Kwong Pastry Bakers", "externalId": "entra-bakers",
        "members": [{"value": "${LING}"}, {"value": "${ORM}", "display": "Orm"}]}"""), sc)
    then:
      1 * groups.create('Kwong Pastry Bakers', 'entra-bakers', [LING, ORM] as Set) >> created
      response.status == 201
      response.location.toString() == "${BASE}/Groups/${created.id}".toString()
  }

  def "a group can be created with as many members as a change may have, and a body bigger than that is refused"() {
    given: "each member as Okta sends it, with its display name and reference: far more than /Users' 64 KiB"
      def ids = (1..ScimGroupApi.MAX_MEMBERS_PER_CHANGE).collect { UUID.randomUUID() }
      def members = ids.collect { """{"value": "${it}", "display": "Kornaphat Sethratanapong", "\$ref": "${BASE}/Users/${it}"}""" }
      def json = """{"displayName": "Kwong Pastry Bakers", "members": [${members.join(',')}]}""".toString()
    when:
      def response = resource.createGroup(body(json), sc)
    then:
      json.length() > 64 * 1024
      1 * groups.create('Kwong Pastry Bakers', null, { Set<UUID> m -> m.size() == ids.size() && m.containsAll(ids) }) >> bakers()
      response.status == 201
    when:
      def tooBig = resource.createGroup(body(json + (' ' * ScimGroupResource.MAX_GROUP_BODY_BYTES)), sc)
    then:
      0 * groups.create(*_)
      tooBig.status == 413
  }

  def "a group the server refuses is a SCIM error: #what"() {
    when:
      def response = resource.createGroup(body(request), sc)
    then:
      _ * groups.create(*_) >> { throw problem }
      response.status == status
      json(response).scimType == scimType
    where:
      what               | request                                                      | problem                                                  || status | scimType
      'no displayName'   | '{"externalId": "x"}'                                       | null                                                     || 400    | 'invalidValue'
      'a bad member id'  | '{"displayName": "tofu", "members": [{"value": "chago"}]}'  | null                                                     || 400    | 'invalidValue'
      'unknown member'   | '{"displayName": "tofu"}'                                   | new ScimGroupApi.UnknownMemberException([LING])          || 400    | 'invalidValue'
      'externalId taken' | '{"displayName": "tofu", "externalId": "e"}'                | new ScimGroupApi.ConflictException('taken')              || 409    | 'uniqueness'
  }

  def "PUT replaces the name and every member, at the version If-Match names"() {
    given:
      def group = bakers()
    when:
      def response = resource.replaceGroup(group.id.toString(), 'W/"2"',
        body("""{"displayName": "Bakers", "members": [{"value": "${ORM}"}]}"""), sc)
    then:
      1 * groups.replace(group.id, 'Bakers', null, [ORM] as Set, 2L) >> bakers([new ScimGroupMember(ORM, 'Orm')], 3)
      response.status == 200
      response.getHeaderString('ETag') == 'W/"3"'
  }

  // ---- patching

  @Unroll
  def "PATCH as Entra ID and Okta send it: #what"() {
    given:
      def group = bakers()
      groups.get(group.id, false) >> group
    when:
      def response = resource.patchGroup(group.id.toString(), null, body("""{
        "schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"], "Operations": ${operations}}"""), sc)
    then:
      1 * groups.patch(group.id, new ScimGroupPatch(name, externalId, setsExternalId, changes), null) >> bakers([], 3)
      response.status == 204
      response.getHeaderString('ETag') == 'W/"3"'
    where:
      what                                | operations                                                                                                       || name           | externalId | setsExternalId | changes
      'add members'                       | """[{"op": "Add", "path": "members", "value": [{"value": "${LING}"}, {"value": "${ORM}"}]}]"""                    || null           | null       | false          | new ScimMemberChanges(null, [LING, ORM] as Set, [] as Set)
      'remove members by value (Entra)'   | """[{"op": "Remove", "path": "members", "value": [{"value": "${LING}"}]}]"""                                      || null           | null       | false          | new ScimMemberChanges(null, [] as Set, [LING] as Set)
      'remove a member by filter (Okta)'  | """[{"op": "remove", "path": "members[value eq \\"${ORM}\\"]"}]"""                                                || null           | null       | false          | new ScimMemberChanges(null, [] as Set, [ORM] as Set)
      'replace every member'              | """[{"op": "replace", "path": "members", "value": [{"value": "${ORM}"}]}]"""                                      || null           | null       | false          | new ScimMemberChanges([ORM] as Set, [] as Set, [] as Set)
      'remove every member'               | """[{"op": "remove", "path": "members"}]"""                                                                       || null           | null       | false          | new ScimMemberChanges([] as Set, [] as Set, [] as Set)
      'rename, with no path (Okta)'       | """[{"op": "replace", "value": {"id": "x", "displayName": "Isaan Bakers"}}]"""                                     || 'Isaan Bakers' | null       | false          | new ScimMemberChanges()
      'rename and drop externalId'        | """[{"op": "Replace", "path": "displayName", "value": "Juad"}, {"op": "remove", "path": "externalId"}]"""         || 'Juad'         | null       | true           | new ScimMemberChanges()
      'add members, schema named'         | """[{"op": "add", "path": "urn:ietf:params:scim:schemas:core:2.0:Group:members", "value": [{"value": "${LING}"}]}]""" || null | null | false | new ScimMemberChanges(null, [LING] as Set, [] as Set)
      'rename, schema named'              | """[{"op": "replace", "path": "urn:ietf:params:scim:schemas:core:2.0:Group:displayName", "value": "Juad"}]""" || 'Juad' | null | false | new ScimMemberChanges()
      'remove every member, schema named' | """[{"op": "remove", "path": "urn:ietf:params:scim:schemas:core:2.0:Group:members"}]""" || null | null | false | new ScimMemberChanges([] as Set, [] as Set, [] as Set)
      'add then remove the same member'   | """[{"op": "add", "path": "members", "value": [{"value": "${LING}"}]}, {"op": "remove", "path": "members[value eq \\"${LING}\\"]"}]""" || null | null | false | new ScimMemberChanges(null, [] as Set, [LING] as Set)
  }

  def "a paging number that isn't one is refused as SCIM's invalidValue"() {
    when:
      def response = resource.findGroups(null, '2', 'lots', null, null, sc)
    then:
      response.status == 400
      (response.entity as String).contains('invalidValue')
      0 * groups.find(*_)
  }

  def "a PATCH that can't be applied is refused without changing anything"() {
    given:
      def group = bakers()
      groups.get(group.id, false) >> group
    when:
      def response = resource.patchGroup(group.id.toString(), null, body(json), sc)
    then:
      response.status == 400
      0 * groups.patch(*_)
    where:
      json << [
        '{}',
        '{"Operations": [{"op": "merge", "path": "members", "value": []}]}',
        '{"Operations": [{"op": "remove"}]}',
        '{"Operations": [{"op": "remove", "path": "displayName"}]}',
        '{"Operations": [{"op": "replace", "path": "urn:ietf:params:scim:schemas:core:2.0:User:displayName", "value": "Chago"}]}',
        '{"Operations": [{"op": "replace", "path": "members.display", "value": "Chago"}]}',
        '{"Operations": [{"op": "add", "path": "description", "value": "Kwong Pastry"}]}',
        '{"Operations": [{"op": "add", "path": "members[value eq \\"x\\"]", "value": []}]}',
        '{"Operations": [{"op": "remove", "path": "members[display eq \\"Ling\\"]"}]}',
        '{"Operations": [{"op": "add", "path": "members", "value": [{"value": "not-an-id"}]}]}',
      ]
  }

  def "a PATCH names only the version If-Match does, and a change the database can't make now is a 503 to retry"() {
    given:
      def group = bakers()
      groups.get(group.id, false) >> group
    when: "no If-Match: no version, as members added and removed at once don't conflict"
      def response = resource.patchGroup(group.id.toString(), null,
        body('{"Operations": [{"op": "add", "path": "members", "value": [{"value": "' + LING + '"}]}]}'), sc)
    then:
      1 * groups.patch(group.id, _ as ScimGroupPatch, null) >> bakers([], 3)
      response.status == 204
    when:
      response = resource.patchGroup(group.id.toString(), 'W/"2"',
        body('{"Operations": [{"op": "replace", "path": "displayName", "value": "Tofu"}]}'), sc)
    then:
      1 * groups.patch(group.id, new ScimGroupPatch('Tofu', null, false, new ScimMemberChanges()), 2L) >>
        { throw new ScimGroupApi.VersionMismatchException() }
      response.status == 412
    when: "two changes that arrived together deadlocked, and this one was chosen to fail"
      response = resource.patchGroup(group.id.toString(), null,
        body('{"Operations": [{"op": "remove", "path": "members"}]}'), sc)
    then:
      1 * groups.patch(*_) >> { throw new jakarta.persistence.PersistenceException('deadlock detected') }
      response.status == 503
      response.getHeaderString('Retry-After') == '5'
    when:
      def deleted = resource.deleteGroup(group.id.toString(), null, sc)
      def missing = resource.deleteGroup(UUID.randomUUID().toString(), null, sc)
    then:
      1 * groups.delete(group.id, null) >> true
      1 * groups.delete(_, null) >> false
      deleted.status == 204
      missing.status == 404
  }
}
