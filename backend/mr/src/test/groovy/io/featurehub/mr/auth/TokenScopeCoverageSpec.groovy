package io.featurehub.mr.auth

import io.featurehub.mr.api.AuthServiceDelegator
import io.featurehub.mr.api.ReadScope
import io.featurehub.mr.api.SessionOnly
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
 * reviewed.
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
    return names.findAll { !it.contains('$') }.unique().collect { name ->
      try {
        Class.forName((name - '.class').replace('/', '.'), false, loader)
      } catch (Throwable ignored) {
        null // a class whose dependencies MR doesn't have can't be one of its resources
      }
    }.findAll { it != null && !it.isInterface() && !Modifier.isAbstract(it.modifiers) && Resource.getPath(it) != null }
  }

  /** the methods Jersey invokes for the resource classes, as the auth listener sees them */
  static List<Method> handlingMethods() {
    def methods = []
    def walk
    walk = { Resource resource ->
      resource.resourceMethods.each { methods << it.invocable.handlingMethod }
      resource.childResources.each { walk(it) }
    }
    resourceClasses().each { walk(Resource.from(it)) }
    return methods.unique()
  }

  static boolean authenticated(Method m) {
    return new AuthApplicationEventListener.AuthInfo(m).requiresAuth
  }

  static String markers(Method m) {
    return (m.isAnnotationPresent(SessionOnly) ? ' @SessionOnly' : '') + (m.isAnnotationPresent(ReadScope) ? ' @ReadScope' : '')
  }

  static List<String> reviewed(String prefix) {
    return TokenScopeCoverageSpec.getResourceAsStream('/token-scope-operations.txt').readLines()
      .collect { it.trim() }
      .findAll { it && !it.startsWith('#') && (prefix == null ? !it.startsWith('hand-written ') : it.startsWith(prefix)) }
      .sort()
  }

  static String describe(Method m) {
    return "${m.declaringClass.simpleName - 'Delegator'}.${m.name}"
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

  def "no operation is both a read and session only"() {
    expect:
      delegators().collectMany { it.declaredMethods as List }
        .findAll { it.isAnnotationPresent(SessionOnly) && it.isAnnotationPresent(ReadScope) }
        .isEmpty()
  }

  def "every method MR authenticates is a generated operation, or a reviewed hand-written one"() {
    given:
      def generated = delegators() as Set
      def authenticatedMethods = handlingMethods().findAll { authenticated(it) }
    when:
      def handWritten = authenticatedMethods.findAll { !generated.contains(it.declaringClass) }
        .collect { "hand-written ${it.declaringClass.simpleName}.${it.name}${markers(it)}".toString() }
        .sort()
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
}
