package io.featurehub.mr.auth

import io.featurehub.mr.api.AuthServiceDelegator
import io.featurehub.mr.api.ReadScope
import io.featurehub.mr.api.SessionOnly
import jakarta.ws.rs.GET
import jakarta.ws.rs.HEAD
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
      def expected = TokenScopeCoverageSpec.getResourceAsStream('/token-scope-operations.txt').readLines()
        .collect { it.trim() }
        .findAll { it && !it.startsWith('#') }
        .sort()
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
}
