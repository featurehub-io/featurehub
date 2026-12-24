package io.featurehub.mr.scim

import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.db.api.ScimAttribute
import io.featurehub.db.api.ScimPeople
import io.featurehub.db.api.ScimPerson
import io.featurehub.db.api.ScimPersonChange
import io.featurehub.db.api.ScimQuery
import io.featurehub.db.api.ScimTokenApi
import io.featurehub.db.api.ScimUserApi
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.core.SecurityContext
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory
import org.glassfish.jersey.server.ResourceConfig
import spock.lang.Specification
import spock.lang.Unroll

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Instant

class ScimResourceSpec extends Specification {
  ScimUserApi users
  ScimTokenApi tokens
  ScimResource resource
  SecurityContext sc
  ObjectMapper mapper = new ObjectMapper()

  static final String BASE = 'https://flags.omuandco.example/scim/v2'

  def setup() {
    users = Mock()
    tokens = Stub() {
      baseUrl() >> BASE
    }
    sc = Mock()
    resource = new ScimResource(users, tokens)
  }

  static InputStream body(String json) {
    return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))
  }

  Map json(Response response) {
    return mapper.readValue(response.entity as String, Map)
  }

  static ScimPerson ling(Map overrides = [:]) {
    def values = [id: UUID.randomUUID(), email: 'lingling@kwongpastry.example', name: 'Lingling Kwong',
                  externalId: 'okta-ling', active: true, version: 3L] + overrides
    return new ScimPerson(values.id as UUID, values.email as String, values.name as String, values.externalId as String,
      values.active as boolean, values.version as long, Instant.parse('2026-12-01T00:00:00Z'),
      Instant.parse('2026-12-02T00:00:00Z'))
  }

  // ---- reading

  def "a person is returned as a SCIM User, with their email as userName and their version as the ETag"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      def response = resource.getUser(person.id.toString(), sc)
      def user = json(response)
    then:
      response.status == 200
      response.mediaType.toString() == 'application/scim+json'
      response.getHeaderString('ETag') == 'W/"3"'
      user.schemas == ['urn:ietf:params:scim:schemas:core:2.0:User']
      user.id == person.id.toString()
      user.userName == 'lingling@kwongpastry.example'
      user.externalId == 'okta-ling'
      user.displayName == 'Lingling Kwong'
      user.active == true
      user.emails == [[value: 'lingling@kwongpastry.example', type: 'work', primary: true]]
      user.meta.resourceType == 'User'
      user.meta.location == "${BASE}/Users/${person.id}".toString()
      user.meta.version == 'W/"3"'
  }

  def "someone SCIM can't see, or an id that isn't one, is 404"() {
    given:
      users.get(_) >> null
    expect:
      resource.getUser(id, sc).status == 404
    where:
      id << [UUID.randomUUID().toString(), 'not-a-uuid']
  }

  def "a filter is passed on as a query, and paging is held to the RFC's bounds"() {
    when:
      def response = resource.findUsers('userName eq "Lingling@KwongPastry.example" or externalId eq "okta-ling"',
        startIndex, count, sc)
      def list = json(response)
    then:
      1 * users.find(new ScimQuery.Or([new ScimQuery.Eq(ScimAttribute.USER_NAME, 'Lingling@KwongPastry.example'),
                                       new ScimQuery.Eq(ScimAttribute.EXTERNAL_ID, 'okta-ling')]), expectedStart, expectedCount) >>
        new ScimPeople(7, [ling()])
      list.schemas == ['urn:ietf:params:scim:api:messages:2.0:ListResponse']
      list.totalResults == 7
      list.startIndex == expectedStart
      list.itemsPerPage == 1
      list.Resources.size() == 1
    where:
      startIndex | count     || expectedStart | expectedCount
      null       | null      || 1             | 100
      '0'        | '1000000' || 1             | 100
      '5'        | '-3'      || 5             | 0
      '2'        | ' 10 '    || 2             | 10
      ''         | ''        || 1             | 100
  }

  @Unroll
  def "a paging number that isn't one is a SCIM 400, not the 404 JAX-RS gives a parameter it can't convert: #query"() {
    given: "the resource as Jersey serves it, so the query is converted as it is for an identity provider"
      def server = GrizzlyHttpServerFactory.createHttpServer(URI.create("http://127.0.0.1:0/"),
        new ResourceConfig().register(resource))
    when:
      def response = HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:${server.listeners[0].port}/scim/v2/Users?$query")).GET().build(),
        HttpResponse.BodyHandlers.ofString())
    then:
      response.statusCode() == 400
      response.body().contains('urn:ietf:params:scim:api:messages:2.0:Error')
      response.body().contains('invalidValue')
      0 * users.find(*_)
    cleanup:
      server?.shutdownNow()
    where:
      query << ['count=abc', 'startIndex=1.5', 'count=12abc']
  }

  def "a paging number too large for an Int is the largest one"() {
    when:
      resource.findUsers(null, '99999999999', '-99999999999', sc)
    then:
      1 * users.find(_, Integer.MAX_VALUE, 0) >> new ScimPeople(0, [])
  }

  @Unroll
  def "a filter FeatureHub can't answer exactly is refused with invalidFilter, before any search: #filter"() {
    when:
      def response = resource.findUsers(filter, null, null, sc)
    then:
      response.status == 400
      json(response).scimType == 'invalidFilter'
      0 * users.find(*_)
    where:
      filter << [
        'userName co "ling"',
        'userName sw "ling"',
        'not (userName eq "ling")',
        'emails.value eq "ling@kwongpastry.example"',
        'emails[type eq "work"] eq "x"',
        'name.givenName eq "Ling"',
        'active eq true',
        'userName pr',
        'urn:ietf:params:scim:schemas:extension:enterprise:2.0:User:employeeNumber eq "1"',
        '((((userName eq "a" or userName eq "b") or userName eq "c") or userName eq "d") or userName eq "e")',
        (1..21).collect { "userName eq \"orm${it}@omuandco.example\"" }.join(' or '),
        'userName eq',
      ]
  }

  def "the schema URN may prefix an attribute, and attribute names aren't case sensitive"() {
    when:
      resource.findUsers('urn:ietf:params:scim:schemas:core:2.0:User:USERNAME eq "orm@omuandco.example"', null, null, sc)
    then:
      1 * users.find(new ScimQuery.Eq(ScimAttribute.USER_NAME, 'orm@omuandco.example'), 1, 100) >> new ScimPeople(0, [])
  }

  // ---- creating

  def "creating a person answers 201 with where they are and their ETag"() {
    given:
      def created = ling(externalId: 'entra-1')
    when:
      def response = resource.createUser(body('''{
        "schemas": ["urn:ietf:params:scim:schemas:core:2.0:User"],
        "userName": "lingling@kwongpastry.example",
        "externalId": "entra-1",
        "name": {"givenName": "Lingling", "familyName": "Kwong"},
        "emails": [{"value": "lingling@kwongpastry.example", "primary": true}],
        "active": "True"
      }'''), sc)
    then:
      1 * users.create(new ScimPersonChange('lingling@kwongpastry.example', 'Lingling Kwong', 'entra-1', true)) >> created
      response.status == 201
      response.location.toString() == "${BASE}/Users/${created.id}".toString()
      response.getHeaderString('ETag') == 'W/"3"'
      json(response).id == created.id.toString()
  }

  def "displayName is preferred over name, and a person can be created inactive"() {
    when:
      resource.createUser(body('''{"userName": "orm@omuandco.example", "displayName": "Orm Kornaphat",
        "name": {"formatted": "Kornaphat Sethratanapong"}, "active": false}'''), sc)
    then:
      1 * users.create(new ScimPersonChange('orm@omuandco.example', 'Orm Kornaphat', null, false)) >> ling()
  }

  @Unroll
  def "a create the server refuses is a SCIM error: #what"() {
    given:
      users.create(_) >> { throw problem }
    when:
      def response = resource.createUser(body('{"userName": "fiona@omuandco.example"}'), sc)
    then:
      response.status == status
      response.mediaType.toString() == 'application/scim+json'
      json(response).scimType == scimType
      json(response).status == status.toString()
    where:
      what           | problem                                         || status | scimType
      'already there' | new ScimUserApi.ConflictException('taken')     || 409    | 'uniqueness'
      'not an email' | new ScimUserApi.InvalidException('bad userName') || 400    | 'invalidValue'
      'seat cap'     | new ScimUserApi.SeatCapException(25)            || 403    | null
      'not allowed'  | new ScimUserApi.NotAllowedException('shared')    || 400    | 'mutability'
  }

  def "a database failure is a 503 the identity provider retries, not a 500"() {
    given:
      users.create(_) >> { throw new jakarta.persistence.PersistenceException('connection pool exhausted') }
    when:
      def response = resource.createUser(body('{"userName": "fiona@omuandco.example"}'), sc)
    then:
      response.status == 503
      response.getHeaderString('Retry-After') == '5'
      response.mediaType.toString() == 'application/scim+json'
  }

  def "a change that can't be made just now is a 503 the identity provider retries"() {
    given:
      users.create(_) >> { throw new ScimUserApi.UnavailableException(7L) }
    when:
      def response = resource.createUser(body('{"userName": "fiona@omuandco.example"}'), sc)
    then:
      response.status == 503
      response.getHeaderString('Retry-After') == '7'
      response.mediaType.toString() == 'application/scim+json'
  }

  def "a body that isn't a JSON object, has no userName, or is too large is refused without reaching the database"() {
    when:
      def response = resource.createUser(body(json), sc)
    then:
      response.status == status
      0 * users._
    where:
      json                                                       || status
      'not json'                                                 || 400
      '["chago"]'                                                || 400
      '{"displayName": "Chago"}'                                 || 400
      '{"userName": "a@b.example", "x": "' + ('x' * 70000) + '"}' || 413
      '{"userName": "a@b.example", "active": "sometimes"}'       || 400
      // two JSON values, not one object: the second isn't quietly dropped
      '{"userName": "a@b.example"} {"active": false}'            || 400
  }

  // ---- replacing and patching

  def "a change the database can't make just now, such as one of two that deadlocked, is a 503 to retry"() {
    when:
      def response = resource.deleteUser(UUID.randomUUID().toString(), null, sc)
    then:
      1 * users.delete(*_) >> { throw new jakarta.persistence.PersistenceException('deadlock detected') }
      response.status == 503
      response.getHeaderString('Retry-After') == '5'
  }

  def "a PUT that leaves out active keeps the person as they are, so a deactivated one stays deactivated"() {
    given:
      def person = ling(active: false)
      users.get(person.id) >> person
    when:
      def response = resource.replaceUser(person.id.toString(), 'W/"3"',
        body('{"userName": "lingling@kwongpastry.example", "displayName": "Ling"}'), sc)
    then:
      1 * users.replace(person.id, new ScimPersonChange('lingling@kwongpastry.example', 'Ling', null, false), 3L) >>
        ling(id: person.id, active: false, version: 4L)
      response.status == 200
  }

  def "a PUT whose userName and primary email differ keeps the userName as the email, however often it is sent"() {
    given:
      def person = ling()
      users.get(person.id) >> person
      def put = '''{"userName": "lingling@kwongpastry.example", "displayName": "Lingling Kwong",
        "emails": [{"value": "ling@omuandco.example", "type": "work", "primary": true}]}'''
    when:
      resource.replaceUser(person.id.toString(), null, body(put), sc)
      resource.replaceUser(person.id.toString(), null, body(put), sc)
    then:
      2 * users.replace(person.id, { it.email == 'lingling@kwongpastry.example' }, 3L) >> person
  }

  def "PUT replaces the person at the version If-Match names, and an old version is 412"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      def response = resource.replaceUser(person.id.toString(), 'W/"3"',
        body('{"userName": "lingling@kwongpastry.example", "displayName": "Ling", "active": false}'), sc)
    then:
      1 * users.replace(person.id, new ScimPersonChange('lingling@kwongpastry.example', 'Ling', null, false), 3L) >>
        ling(id: person.id, active: false, version: 4L)
      response.status == 200
      response.getHeaderString('ETag') == 'W/"4"'
    when: "an If-Match of another version than the one read is refused before anything changes"
      response = resource.replaceUser(person.id.toString(), 'W/"2"', body('{"userName": "x@omuandco.example"}'), sc)
    then:
      0 * users.replace(*_)
      response.status == 412
    when: "a change made between reading and replacing is caught by the version read"
      response = resource.replaceUser(person.id.toString(), 'W/"3"', body('{"userName": "x@omuandco.example"}'), sc)
    then:
      1 * users.replace(person.id, _, 3L) >> { throw new ScimUserApi.VersionMismatchException() }
      response.status == 412
    when: "an If-Match that can't be a version of this person"
      response = resource.replaceUser(person.id.toString(), '"abc"', body('{"userName": "x@omuandco.example"}'), sc)
    then:
      response.status == 412
      0 * users.replace(*_)
  }

  @Unroll
  def "PATCH as Entra ID and Okta send it: #what"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      def response = resource.patchUser(person.id.toString(), null, body("""{
        "schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"],
        "Operations": ${operations}
      }"""), sc)
    then:
      1 * users.replace(person.id, expected, 3L) >> person
      response.status == 200
    where:
      what                                     | operations                                                                                || expected
      'deactivate, with a string'              | '[{"op": "Replace", "path": "active", "value": "False"}]'                                 || new ScimPersonChange('lingling@kwongpastry.example', 'Lingling Kwong', 'okta-ling', false)
      'deactivate, with no path'               | '[{"op": "replace", "value": {"active": false}}]'                                         || new ScimPersonChange('lingling@kwongpastry.example', 'Lingling Kwong', 'okta-ling', false)
      'new userName'                           | '[{"op": "replace", "path": "userName", "value": "ling@omuandco.example"}]'               || new ScimPersonChange('ling@omuandco.example', 'Lingling Kwong', 'okta-ling', true)
      'new primary email, which userName wins over' | '[{"op": "Replace", "path": "emails[type eq \\"work\\"].value", "value": "ling@omuandco.example"}]' || new ScimPersonChange('lingling@kwongpastry.example', 'Lingling Kwong', 'okta-ling', true)
      'new displayName and externalId'         | '[{"op": "Add", "path": "displayName", "value": "หลิงหลิง"}, {"op": "replace", "path": "externalId", "value": "entra-9"}]' || new ScimPersonChange('lingling@kwongpastry.example', 'หลิงหลิง', 'entra-9', true)
      'dotted paths with no path'              | '[{"op": "replace", "value": {"displayName": "Ling Kwong", "name.givenName": "Ling"}}]'   || new ScimPersonChange('lingling@kwongpastry.example', 'Ling Kwong', 'okta-ling', true)
      'remove externalId'                      | '[{"op": "remove", "path": "externalId"}]'                                                || new ScimPersonChange('lingling@kwongpastry.example', 'Lingling Kwong', null, true)
      'only name.formatted'                    | '[{"op": "replace", "path": "name.formatted", "value": "Ling Kwong"}]'                   || new ScimPersonChange('lingling@kwongpastry.example', 'Ling Kwong', 'okta-ling', true)
      'only givenName and familyName'          | '[{"op": "replace", "path": "name.givenName", "value": "Orm"}, {"op": "replace", "path": "name.familyName", "value": "Kornaphat"}]' || new ScimPersonChange('lingling@kwongpastry.example', 'Orm Kornaphat', 'okta-ling', true)
      'only name, with no path'                | '[{"op": "replace", "value": {"name": {"formatted": "Sirilak Kwong"}}}]'                 || new ScimPersonChange('lingling@kwongpastry.example', 'Sirilak Kwong', 'okta-ling', true)
  }

  def "the same PATCH of displayName and name.givenName sent again keeps the same name"() {
    given:
      def person = ling()
      def renamed = new ScimPerson(person.id, person.email, 'Ling Kwong', person.externalId, true, person.version,
        person.whenCreated, person.whenUpdated)
      users.get(person.id) >>> [person, renamed]
      def patch = '''{"schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"],
        "Operations": [{"op": "replace", "value": {"displayName": "Ling Kwong", "name.givenName": "Ling"}}]}'''
    when:
      resource.patchUser(person.id.toString(), null, body(patch), sc)
      resource.patchUser(person.id.toString(), null, body(patch), sc)
    then:
      2 * users.replace(person.id, { it.name == 'Ling Kwong' }, 3L) >> renamed
  }

  @Unroll
  def "a blank name value doesn't make a lone part of the name whole: #operations"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      resource.patchUser(person.id.toString(), null, body("""{
        "schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"],
        "Operations": ${operations}
      }"""), sc)
    then:
      1 * users.replace(person.id, { it.name == 'Lingling Kwong' }, 3L) >> person
    where:
      operations << [
        '[{"op": "replace", "path": "name", "value": {"givenName": "Jane", "formatted": ""}}]',
        '[{"op": "replace", "value": {"displayName": " ", "name.givenName": "Orm"}}]',
        '[{"op": "replace", "path": "name", "value": {"givenName": "Orm", "familyName": ""}}]',
      ]
  }

  @Unroll
  def "a PATCH of only one part of the name leaves the name as it is, as the rest isn't kept apart: #operations"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      def response = resource.patchUser(person.id.toString(), null, body("""{
        "schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"],
        "Operations": ${operations}
      }"""), sc)
    then:
      1 * users.replace(person.id, { it.name == 'Lingling Kwong' && it.active }, 3L) >> person
      response.status == 200
    where:
      operations << [
        '[{"op": "replace", "path": "name.givenName", "value": "Ling"}]',
        '[{"op": "replace", "path": "name.familyName", "value": "Sethratanapong"}]',
        '[{"op": "replace", "value": {"name": {"givenName": "Orm"}}}]',
      ]
  }

  def "a deactivation sent with only one part of the name still deactivates, as Entra ID sends them together"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      def response = resource.patchUser(person.id.toString(), null, body("""{
        "schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"],
        "Operations": [{"op": "Replace", "path": "active", "value": "False"},
          {"op": "Replace", "path": "name.givenName", "value": "Ling"}]
      }"""), sc)
    then:
      1 * users.replace(person.id, new ScimPersonChange('lingling@kwongpastry.example', 'Lingling Kwong', 'okta-ling', false), 3L) >> person
      response.status == 200
  }

  @Unroll
  def "a PATCH of attributes FeatureHub doesn't keep is ignored, so a deactivation sent with it still happens: #what"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      def response = resource.patchUser(person.id.toString(), null, body("""{
        "schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"],
        "Operations": [{"op": "Replace", "path": "active", "value": "False"}, ${operation}]
      }"""), sc)
    then:
      1 * users.replace(person.id, new ScimPersonChange('lingling@kwongpastry.example', 'Lingling Kwong', 'okta-ling', false), 3L) >> person
      response.status == 200
    where:
      what                         | operation
      'a mobile number'            | '{"op": "Replace", "path": "phoneNumbers[type eq \\"mobile\\"].value", "value": "+66 81 234 5678"}'
      'a new work number'          | '{"op": "Add", "path": "phoneNumbers[type eq \\"work\\"].value", "value": "+66 43 123 456"}'
      'a removed number'           | '{"op": "Remove", "path": "phoneNumbers[type eq \\"fax\\"].value"}'
      'a work address'             | '{"op": "Replace", "path": "addresses[type eq \\"work\\"].locality", "value": "Khon Kaen"}'
      'a title'                    | '{"op": "Replace", "path": "title", "value": "Pastry chef"}'
      'an email of another type'   | '{"op": "Replace", "path": "emails[type eq \\"other\\"].value", "value": "ling@omuandco.example"}'
      'an enterprise attribute'    | '{"op": "Replace", "path": "urn:ietf:params:scim:schemas:extension:enterprise:2.0:User:department", "value": "Isaan"}'
      'an enterprise manager'      | '{"op": "Add", "path": "urn:ietf:params:scim:schemas:extension:enterprise:2.0:User:manager", "value": "orm"}'
      'several, with no path'      | '{"op": "Replace", "value": {"title": "Baker", "phoneNumbers[type eq \\"mobile\\"].value": "+66 81"}}'
  }

  def "a PATCH sent without If-Match is made again on what is there now, when the person changed after it was read"() {
    given:
      def person = ling(version: 8L)
      def changed = ling(id: person.id, name: 'Orm Kornaphat', version: 9L)
      users.get(person.id) >>> [person, changed]
    when:
      def response = resource.patchUser(person.id.toString(), null,
        body('{"Operations": [{"op": "replace", "path": "active", "value": false}]}'), sc)
    then:
      1 * users.replace(person.id, _, 8L) >> { throw new ScimUserApi.VersionMismatchException() }
    then:
      1 * users.replace(person.id, new ScimPersonChange('lingling@kwongpastry.example', 'Orm Kornaphat', 'okta-ling', false), 9L) >>
        ling(id: person.id, name: 'Orm Kornaphat', active: false, version: 10L)
      response.status == 200
      response.getHeaderString('ETag') == 'W/"10"'
  }

  def "a PUT sent without If-Match is made again when the person changed after it was read"() {
    given:
      def person = ling(version: 8L)
      users.get(person.id) >>> [person, ling(id: person.id, version: 9L)]
    when:
      def response = resource.replaceUser(person.id.toString(), null,
        body('{"userName": "lingling@kwongpastry.example", "displayName": "Ling", "active": false}'), sc)
    then:
      1 * users.replace(person.id, _, 8L) >> { throw new ScimUserApi.VersionMismatchException() }
    then:
      1 * users.replace(person.id, new ScimPersonChange('lingling@kwongpastry.example', 'Ling', null, false), 9L) >>
        ling(id: person.id, active: false, version: 10L)
      response.status == 200
  }

  def "a change without If-Match that keeps losing to others is a 412 after a few tries, not a loop"() {
    given:
      def person = ling(version: 8L)
      users.get(person.id) >> person
    when:
      def response = resource.patchUser(person.id.toString(), null,
        body('{"Operations": [{"op": "replace", "path": "displayName", "value": "Tofu"}]}'), sc)
    then:
      3 * users.replace(person.id, _, 8L) >> { throw new ScimUserApi.VersionMismatchException() }
      response.status == 412
  }

  def "a PATCH that changes nothing about the name keeps it"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      resource.patchUser(person.id.toString(), null, body("""{
        "schemas": ["urn:ietf:params:scim:api:messages:2.0:PatchOp"],
        "Operations": [{"op": "remove", "path": "name.familyName"}, {"op": "replace", "path": "active", "value": true}]
      }"""), sc)
    then:
      1 * users.replace(person.id, { it.name == 'Lingling Kwong' }, 3L) >> person
  }

  def "a PATCH that isn't one is refused without changing anything"() {
    given:
      def person = ling()
      users.get(person.id) >> person
    when:
      def response = resource.patchUser(person.id.toString(), null, body(json), sc)
    then:
      response.status == 400
      0 * users.replace(*_)
    where:
      json << [
        '{}',
        '{"Operations": [{"op": "merge", "path": "active", "value": false}]}',
        '{"Operations": [{"op": "remove"}]}',
        '{"Operations": [{"op": "replace", "value": "x"}]}',
        '{"Operations": [{"op": "replace", "path": "displayName"}]}',
        '{"Operations": [{"op": "add", "path": "displayName", "value": null}]}',
        '{"Operations": [{"op": "replace", "value": {"displayName": null}}]}',
        '{"Operations": [' + (1..51).collect { '{"op": "replace", "path": "displayName", "value": "juad"}' }.join(',') + ']}',
      ]
  }

  def "PATCH with If-Match changes the version it read, so a change made meanwhile is a 412, not lost"() {
    given:
      def person = ling(version: 8L)
      users.get(person.id) >> person
    when:
      def response = resource.patchUser(person.id.toString(), 'W/"8"',
        body('{"Operations": [{"op": "replace", "path": "displayName", "value": "Tofu"}]}'), sc)
    then:
      1 * users.replace(person.id, _, 8L) >> { throw new ScimUserApi.VersionMismatchException() }
      response.status == 412
  }

  def "PATCH with an If-Match of another version than the one read is refused before anything changes"() {
    given:
      def person = ling(version: 8L)
      users.get(person.id) >> person
    when: "the version read is older than the one named, as another change came in between"
      def response = resource.patchUser(person.id.toString(), 'W/"9"',
        body('{"Operations": [{"op": "replace", "path": "displayName", "value": "Tofu"}]}'), sc)
    then:
      0 * users.replace(*_)
      response.status == 412
    when: "it names the version read"
      response = resource.patchUser(person.id.toString(), 'W/"8"',
        body('{"Operations": [{"op": "replace", "path": "displayName", "value": "Tofu"}]}'), sc)
    then:
      1 * users.replace(person.id, _, 8L) >> person
      response.status == 200
  }

  // ---- deleting

  def "DELETE answers 204, or 404 for someone SCIM can't see"() {
    given:
      def id = UUID.randomUUID()
    when:
      def deleted = resource.deleteUser(id.toString(), null, sc)
    then:
      1 * users.delete(id, null) >> true
      deleted.status == 204
    when:
      def missing = resource.deleteUser(id.toString(), 'W/"5"', sc)
    then:
      1 * users.delete(id, 5L) >> false
      missing.status == 404
  }

  // ---- discovery

  def "the discovery endpoints say what FeatureHub supports"() {
    when:
      def config = json(resource.serviceProviderConfig(sc))
      def types = json(resource.resourceTypes(sc))
      def schemas = json(resource.schemas(sc))
    then:
      config.patch.supported == true
      config.bulk.supported == false
      config.filter.supported == true
      config.filter.maxResults == 100
      config.sort.supported == false
      config.etag.supported == true
      config.changePassword.supported == false
      config.authenticationSchemes*.type == ['oauthbearertoken']
      types.Resources*.name == ['User', 'Group']
      types.Resources*.endpoint == ['/Users', '/Groups']
      schemas.Resources*.id == ['urn:ietf:params:scim:schemas:core:2.0:User', 'urn:ietf:params:scim:schemas:core:2.0:Group']
      resource.resourceType('User', sc).status == 200
      resource.resourceType('Group', sc).status == 200
      resource.resourceType('Role', sc).status == 404
      resource.schema('urn:ietf:params:scim:schemas:core:2.0:User', sc).status == 200
      resource.schema('urn:ietf:params:scim:schemas:core:2.0:Group', sc).status == 200
      resource.schema('urn:ietf:params:scim:schemas:extension:enterprise:2.0:User', sc).status == 404
  }
}
