package io.featurehub.db.scheduledrollout

import io.featurehub.app.db.utils.CommonDbFeature
import jakarta.ws.rs.core.FeatureContext
import org.testcontainers.DockerClientFactory
import org.testcontainers.postgresql.PostgreSQLContainer

import java.lang.reflect.Proxy

/**
 * A PostgreSQL server, with the database made by the migrations as a server that starts does, as this JVM's default
 * database. It has to be started before anything uses the default database. It is stopped when the JVM ends.
 */
class PostgresDatabase {
  private static boolean started = false

  /** only the JVM that is started for it uses PostgreSQL, and only where there is Docker to run it with */
  static boolean isAvailable() {
    Boolean.getBoolean("featurehub.test.postgres") && DockerClientFactory.instance().isDockerAvailable()
  }

  static synchronized void start() {
    if (started || !available) return
    started = true
    def server = new PostgreSQLContainer("postgres:16-alpine")
    server.start()
    System.setProperty("db.url", server.jdbcUrl)
    System.setProperty("db.username", server.username)
    System.setProperty("db.password", server.password)
    System.setProperty("db.minconnections", "3")
    System.setProperty("db.maxconnections", "20")
    def context = Proxy.newProxyInstance(FeatureContext.classLoader, [FeatureContext] as Class[], { proxy, method, args -> proxy })
    new CommonDbFeature().configure(context as FeatureContext)
  }
}
