package io.featurehub.mr.auth

import io.featurehub.mr.api.AuthServiceDelegator
import io.featurehub.mr.api.McpEndpoint
import io.featurehub.mr.api.ReadScope
import io.featurehub.mr.api.ScimEndpoint
import io.featurehub.mr.api.SessionOnly
import io.featurehub.mr.api.TokenScope
import io.featurehub.db.api.tokens.TokenScopes
import jakarta.ws.rs.GET
import jakarta.ws.rs.HEAD
import org.glassfish.jersey.server.model.Resource
import spock.lang.Specification

import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.jar.JarFile

/**
 * A read-only token may call every operation listed here as a read, and no token may call one listed as session only.
 * The lists are kept in src/test/resources/token-scope-operations.txt, so a new GET, a new read-only POST or a new
 * session-only operation shows up in review.
 *
 * When this fails, check each new or removed operation:
 * - a GET that changes something must be marked @SessionOnly in its spec (x-java-annotations), or not be a GET;
 * - a POST, PUT or DELETE that only reads may be marked @ReadScope;
 * then replace the file with the "actual" list printed in the failure.
 *
 * The markers are read from the method Jersey invokes, and Java doesn't inherit annotations from an interface or an
 * overridden method. So it also walks the Jersey resource model of every resource class on MR's classpath: each method
 * MR authenticates must be a generated delegator's (whose markers come from the spec), or be on the file's
 * "hand-written" list with its markers, which is how a hand-written resource, or one that subclasses a delegator, gets
 * reviewed. The walk includes static nested resource classes, and follows sub-resource locators to the class they
 * return (as declared: a locator returning Object or an interface can't be followed, so it needs its own review).
 */
class TokenScopeCoverageSpec extends Specification {
  static List<Class<?>> delegators() {
    def location = AuthServiceDelegator.protectionDomain.codeSource.location
    def names = []
    def file = new File(location.toURI())
    if (file.isDirectory()) {
      new File(file, 'io/featurehub/mr/api').eachFile { f -> names << f.name }
    } else {
      new JarFile(file).withCloseable { jar ->
        jar.entries().each { e ->
          if (e.name.startsWith('io/featurehub/mr/api/') && !e.name.substring('io/featurehub/mr/api/'.length()).contains('/')) {
            names << e.name.substring('io/featurehub/mr/api/'.length())
          }
        }
      }
    }

    return names.findAll { it.endsWith('ServiceDelegator.class') }
      .collect { Class.forName("io.featurehub.mr.api.${it - '.class'}") }
  }

  /** every concrete JAX-RS resource class in io.featurehub on the classpath, whether or not MR registers it */
  static List<Class<?>> resourceClasses() {
    def names = []
    System.getProperty('java.class.path').split(File.pathSeparator).each { entry ->
      def file = new File(entry)
      if (file.isDirectory()) {
        def base = new File(file, 'io/featurehub')
        if (base.exists()) {
          base.eachFileRecurse { f ->
            if (f.name.endsWith('.class')) {
              names << file.toPath().relativize(f.toPath()).toString().replace(File.separator, '/')
            }
          }
        }
      } else if (file.name.endsWith('.jar')) {
        new JarFile(file).withCloseable { jar ->
          jar.entries().each { e ->
            if (e.name.startsWith('io/featurehub/') && e.name.endsWith('.class')) {
              names << e.name
            }
          }
        }
      }
    }

    def loader = TokenScopeCoverageSpec.classLoader
    return names.unique().collect { name ->
      try {
        Class.forName((name - '.class').replace('/', '.'), false, loader)
      } catch (Throwable ignored) {
        null // a class whose dependencies MR doesn't have can't be one of its resources
      }
    }.findAll { Class<?> c -> c != null && !c.getName().contains('Spec$') && isResourceClass(c) } // not a spec's fixtures
  }

  /** a class Jersey could register: concrete, top level or static nested, and with @Path */
  static boolean isResourceClass(Class<?> c) {
    try {
      return !c.isInterface() && !Modifier.isAbstract(c.getModifiers()) && !c.isAnonymousClass() && !c.isLocalClass() &&
        (c.getEnclosingClass() == null || Modifier.isStatic(c.getModifiers())) && Resource.getPath(c) != null
    } catch (Throwable ignored) {
      return false // its annotations need a class MR doesn't have, so MR can't register it either
    }
  }

  /**
   * the methods Jersey invokes for [classes], as the auth listener sees them, following sub-resource locators to the
   * classes they return
   */
  static List<Method> handlingMethods(List<Class<?>> classes = resourceClasses()) {
    def methods = []
    def seen = [] as Set
    def walk
    walk = { Resource resource ->
      resource.resourceMethods.each { methods << it.invocable.handlingMethod }
      if (resource.resourceLocator != null) {
        Class<?> target = resource.resourceLocator.invocable.handlingMethod.returnType
        if (seen.add(target)) {
          walk(Resource.builder(target).build())
        }
      }
      resource.childResources.each { walk(it) }
    }
    classes.each { if (seen.add(it)) walk(Resource.from(it)) }
    return methods.unique()
  }

  /** the authenticated methods among [methods] that aren't the generated delegators', as the hand-written list has them */
  static List<String> handWritten(List<Method> methods) {
    def generated = delegators() as Set
    return methods.findAll { authenticated(it) && !generated.contains(it.declaringClass) }
      .collect { "hand-written ${it.declaringClass.getSimpleName()}.${it.name}${markers(it)}".toString() }
      .sort()
  }

  static boolean authenticated(Method m) {
    return new AuthApplicationEventListener.AuthInfo(m).requiresAuth
  }

  static String markers(Method m) {
    return (m.isAnnotationPresent(SessionOnly) ? ' @SessionOnly' : '') + (m.isAnnotationPresent(ReadScope) ? ' @ReadScope' : '') +
      (m.isAnnotationPresent(McpEndpoint) ? ' @McpEndpoint' : '') +
      (m.isAnnotationPresent(ScimEndpoint) ? ' @ScimEndpoint' : '')
  }

  static List<String> reviewed(String prefix) {
    return TokenScopeCoverageSpec.getResourceAsStream('/token-scope-operations.txt').readLines()
      .collect { it.trim() }
      .findAll { it && !it.startsWith('#') && (prefix == null ? !it.startsWith('hand-written ') : it.startsWith(prefix)) }
      .sort()
  }

  static String describe(Method m) {
    return "${m.declaringClass.getSimpleName() - 'Delegator'}.${m.name}"
  }

  /** the JAX-RS method annotations are on the generated service interface the delegator implements */
  static boolean isGet(Method m) {
    def candidates = [m] + m.declaringClass.interfaces.collect { iface ->
      try {
        iface.getMethod(m.name, m.parameterTypes)
      } catch (NoSuchMethodException ignored) {
        null
      }
    }.findAll()
    return candidates.any { it.isAnnotationPresent(GET) || it.isAnnotationPresent(HEAD) }
  }

  static List<String> actual() {
    def lines = []
    delegators().each { clazz ->
      clazz.declaredMethods.findAll { Modifier.isPublic(it.modifiers) }.each { m ->
        def isGet = isGet(m)
        if (m.isAnnotationPresent(SessionOnly)) {
          lines << "session-only ${describe(m)}"
        } else if (isGet) {
          lines << "read GET ${describe(m)}"
        } else if (m.isAnnotationPresent(ReadScope)) {
          lines << "read @ReadScope ${describe(m)}"
        } else if (m.isAnnotationPresent(TokenScope)) {
          lines << "scope ${m.getAnnotation(TokenScope).value().join(' ')} ${describe(m)}"
        } else {
          lines << "unscoped ${describe(m)}"
        }
      }
    }
    return lines.sort()
  }

  def "the read and session only operations are the ones reviewed"() {
    given:
      def expected = reviewed(null)
    when:
      def found = actual()
      if (found != expected) {
        println "actual token scope operations:\n" + found.join('\n')
      }
    then:
      found == expected
  }

  def "every operation that changes something names the scopes a token needs for it, and they are real scopes"() {
    when:
      def lines = actual()
      def unscoped = lines.findAll { it.startsWith('unscoped ') }
      def unknown = delegators().collectMany { it.declaredMethods as List }
        .findAll { it.isAnnotationPresent(TokenScope) }
        .collectMany { m -> m.getAnnotation(TokenScope).value().findAll { !TokenScopes.INSTANCE.known.contains(it) }
          .collect { "${describe(m)}: ${it}".toString() } }
    then: "an operation without @TokenScope needs one in its spec (x-java-annotations), or to be a read or session only"
      unscoped == []
      unknown == []
  }

  def "no operation is a read or session only and also names token scopes"() {
    expect:
      delegators().collectMany { it.declaredMethods as List }
        .findAll { it.isAnnotationPresent(TokenScope) &&
          (it.isAnnotationPresent(SessionOnly) || it.isAnnotationPresent(ReadScope) || isGet(it)) }
        .isEmpty()
  }

  def "no operation is both a read and session only"() {
    expect:
      delegators().collectMany { it.declaredMethods as List }
        .findAll { it.isAnnotationPresent(SessionOnly) && it.isAnnotationPresent(ReadScope) }
        .isEmpty()
  }

  def "every method MR authenticates is a generated operation, or a reviewed hand-written one"() {
    when:
      def handWritten = handWritten(handlingMethods())
      if (handWritten != reviewed('hand-written ')) {
        println "actual hand-written authenticated methods:\n" + handWritten.join('\n')
      }
    then:
      handWritten == reviewed('hand-written ')
  }

  def "Jersey invokes the generated delegators' own methods, which carry the markers"() {
    given: "every authenticated operation of the generated API"
      def operations = delegators().collectMany { clazz ->
        clazz.declaredMethods.findAll { Modifier.isPublic(it.modifiers) && authenticated(it) } as List
      } as Set
    expect: "the resource model hands each one to the delegator's method itself"
      !operations.isEmpty()
      handlingMethods().findAll { operations.contains(it) } as Set == operations
  }

  // not public resources of MR: fixtures for the walk
  @jakarta.ws.rs.Path("/kwong-pastry")
  static class PastryResource {
    @jakarta.ws.rs.POST
    String order(String order, @jakarta.ws.rs.core.Context jakarta.ws.rs.core.SecurityContext ctx) { return order }

    @jakarta.ws.rs.Path("branches/{name}")
    Branch branch() { return new Branch() }
  }

  /** returned by a locator, so it has no @Path of its own */
  static class Branch {
    @jakarta.ws.rs.DELETE
    void close(@jakarta.ws.rs.core.Context jakarta.ws.rs.core.SecurityContext ctx) {}
  }

  def "a static nested resource, and the class a locator returns, are walked and need review"() {
    expect: "the nested resource is found on the classpath"
      isResourceClass(PastryResource)
      !isResourceClass(Branch)
    and: "both authenticated methods turn up as hand-written, so an unreviewed one fails the comparison above"
      handWritten(handlingMethods([PastryResource])) ==
        ['hand-written Branch.close', 'hand-written PastryResource.order']
  }
}
