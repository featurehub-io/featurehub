package io.featurehub.mr.auth

import jakarta.ws.rs.GET
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.SecurityContext
import org.glassfish.jersey.server.model.Resource
import spock.lang.Specification

import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.jar.JarFile

/**
 * MR authenticates a request only when the resource method it reaches takes a SecurityContext (see
 * AuthApplicationEventListener.AuthInfo). Any other method is public. That is opt-in, so a new hand-written resource
 * that reads the caller some other way would be unauthenticated without anyone noticing.
 *
 * This walks the Jersey resource model of every resource class on MR's classpath under [ROOTS] (FeatureHub's own, and
 * cd.connect, whose JerseyPrometheusResource common-web registers) and fails unless each method Jersey
 * can invoke is either authenticated or on the reviewed list of public methods in
 * src/test/resources/public-operations.txt. It also fails on a sub-resource locator (a @Path method without an HTTP
 * method, whose resource is only known at request time) that isn't on the list, because the static model can't show
 * what its resource does.
 *
 * When it fails, check each method it names: if it should be authenticated, give it a SecurityContext parameter (in
 * the spec, a bearerAuth security requirement); if it really is public, add it to the file.
 */
class AuthenticatedResourcesSpec extends Specification {
  /**
   * the packages scanned: everything a FeatureHub module ships. Other libraries on the classpath register no
   * resources with MR; a new one that did would need adding here.
   */
  static final List<String> ROOTS = ['io/featurehub/', 'cd/connect/']

  /** every concrete JAX-RS resource class under [ROOTS] on the classpath, whether or not MR registers it */
  static List<Class<?>> resourceClasses() {
    def names = []
    System.getProperty('java.class.path').split(File.pathSeparator).each { entry ->
      def file = new File(entry)
      if (file.isDirectory()) {
        ROOTS.each { root ->
          def base = new File(file, root)
          if (base.exists()) {
            base.eachFileRecurse { f ->
              if (f.name.endsWith('.class')) {
                names << file.toPath().relativize(f.toPath()).toString().replace(File.separator, '/')
              }
            }
          }
        }
      } else if (file.name.endsWith('.jar')) {
        new JarFile(file).withCloseable { jar ->
          jar.entries().each { e ->
            if (ROOTS.any { e.name.startsWith(it) } && e.name.endsWith('.class')) {
              names << e.name
            }
          }
        }
      }
    }

    def loader = AuthenticatedResourcesSpec.classLoader
    return names.findAll { !it.contains('$') }.unique().collect { name ->
      try {
        Class.forName((name - '.class').replace('/', '.'), false, loader)
      } catch (Throwable ignored) {
        null // a class whose dependencies MR doesn't have can't be one of its resources
      }
    }.findAll { Class<?> c -> c != null && isResource(c) }
  }

  static boolean isResource(Class<?> c) {
    try {
      return !c.isInterface() && !Modifier.isAbstract(c.getModifiers()) && Resource.getPath(c) != null &&
        !c.getName().contains('.test.') && !c.getSimpleName().endsWith('Spec')
    } catch (Throwable ignored) {
      return false // its annotations need a class MR doesn't have, so MR can't register it either
    }
  }

  static class Found {
    List<Method> methods = []
    List<Method> locators = []
  }

  static Found walk(List<Class<?>> classes = resourceClasses()) {
    def found = new Found()
    def visit
    visit = { Resource resource ->
      resource.resourceMethods.each { found.methods << it.invocable.handlingMethod }
      if (resource.resourceLocator != null) {
        found.locators << resource.resourceLocator.invocable.handlingMethod
      }
      resource.childResources.each { visit(it) }
    }
    classes.each { visit(Resource.from(it)) }
    found.methods = found.methods.unique()
    found.locators = found.locators.unique()
    return found
  }

  static List<String> publicMethods(Found found) {
    return found.methods.findAll { !new AuthApplicationEventListener.AuthInfo(it).requiresAuth }
      .collect { describe(it) }.unique().sort()
  }

  static String describe(Method m) {
    return "${m.declaringClass.getName()}.${m.name}"
  }

  static List<String> reviewed(String kind) {
    return AuthenticatedResourcesSpec.getResourceAsStream('/public-operations.txt').readLines()
      .collect { it.trim() }
      .findAll { it && !it.startsWith('#') && it.startsWith(kind + ' ') }
      .collect { it.substring(kind.length() + 1).trim() }
      .sort()
  }

  def "every method a request can reach is authenticated, or reviewed as public"() {
    given:
      def expected = reviewed('public')
    when:
      def actual = publicMethods(walk())
    then:
      // a failure prints both lists: add the new public ones to public-operations.txt only if they are meant to be
      actual == expected
  }

  def "there is no sub-resource locator that hasn't been reviewed"() {
    expect:
      walk().locators.collect { describe(it) }.unique().sort() == reviewed('locator')
  }

  def "the walk finds the generated API's resources, and ones outside io.featurehub, so an empty list can't pass by accident"() {
    when:
      def methods = walk().methods
    then:
      methods.size() > 100
      methods.any { describe(it).endsWith('PersonServiceDelegator.findPeople') }
      methods.any { describe(it) == 'cd.connect.jersey.common.JerseyPrometheusResource.metrics' }
  }

  @Path("/omu-and-co")
  static class BakeryResource {
    @GET
    String menu(@Context SecurityContext securityContext) { return 'kwong pastry' }

    @POST
    @Path("orders")
    String order(String order) { return order } // forgot its SecurityContext

    @Path("branches/{name}")
    BakeryResource branch() { return this }
  }

  def "a method without a SecurityContext, and a locator, are both found, even below the top of a resource"() {
    when:
      def found = walk([BakeryResource])
    then:
      publicMethods(found) == ["${BakeryResource.name}.order".toString()]
      found.locators.collect { describe(it) } == ["${BakeryResource.name}.branch".toString()]
  }
}
