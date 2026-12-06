package io.featurehub.app.db.utils

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.Database
import io.ebean.DatabaseFactory
import io.ebean.config.DatabaseConfig
import io.ebean.datasource.DataSourceConfig
import io.ebean.datasource.DataSourceFactory
import io.ebean.migration.MigrationConfig
import io.ebean.migration.MigrationRunner
import io.featurehub.health.HealthSource
import io.featurehub.utils.FallbackPropertyConfig
import jakarta.inject.Singleton
import jakarta.ws.rs.core.Feature
import jakarta.ws.rs.core.FeatureContext
import org.glassfish.jersey.internal.inject.AbstractBinder
import org.glassfish.jersey.server.spi.Container
import org.glassfish.jersey.server.spi.ContainerLifecycleListener
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.*

open class CommonDbFeature : Feature {
  private val log: Logger = LoggerFactory.getLogger(CommonDbFeature::class.java)

  @ConfigKey("db.username")
  var username: String? = null

  @ConfigKey("db.password")
  var password: String? = null

  @ConfigKey("db.connections")
  var maxConnections: Int? = -1

  @ConfigKey("db.run-migrations")
  var runMigrations: Boolean? = true

  @ConfigKey("db.enable-change-sets")
  var enableChangesets: Boolean? = false

  init {
    DeclaredConfigResolver.resolve(this)
  }

  internal class FeatureHubDatabaseSource constructor(
    val dsConfig: DataSourceConfig,
    val migrationConfig: MigrationConfig
  )

  companion object {
    private const val REPLICA = "db-replica"

    /** the environment variable prefix for a datasource: DB_ or DB_REPLICA_ (no environment variable can hold a -) */
    @JvmStatic
    fun envPrefix(prefix: String): String = prefix.uppercase().replace("-", "_") + "_"

    /**
     * The settings for a datasource (db or db-replica), as Ebean's DataSourceConfig.loadSettings reads them
     * (datasource.<prefix>.<setting>), from system properties (db-replica.url) and environment variables
     * (DB_REPLICA_URL, or db-replica.url where the platform allows it).
     */
    @JvmStatic
    fun datasourceProperties(prefix: String, systemProperties: Map<*, *>, environment: Map<String, String>): Properties {
      val p = Properties()
      val propertyPrefix = "$prefix."

      systemProperties.forEach { (k, v) ->
        if (k is String && k.startsWith(propertyPrefix) && v != null) {
          p["datasource.$k"] = v
        }
      }

      val sysEnvPrefix = envPrefix(prefix)
      // DB_ also starts DB_REPLICA_, and those belong to the replica
      val notOurs = if (prefix != REPLICA && envPrefix(REPLICA).startsWith(sysEnvPrefix)) envPrefix(REPLICA) else null

      environment.forEach { (k, v) ->
        if (k.startsWith(sysEnvPrefix) && (notOurs == null || !k.startsWith(notOurs))) {
          p["datasource.$prefix." + k.substring(sysEnvPrefix.length).lowercase().replace("_", ".")] = v
        } else if (k.startsWith(propertyPrefix)) {
          p["datasource.$k"] = v
        }
      }

      return p
    }
  }

  private fun supportHome(dbUrl: String): String =
    dbUrl.replace("\$home", System.getProperty("user.home"))


  private fun configureDataSource(prefix: String): FeatureHubDatabaseSource {

    val p = datasourceProperties(prefix, System.getProperties(), System.getenv())

    val dsConfig = DataSourceConfig()

    dsConfig.loadSettings(p, prefix)

    dsConfig.url = supportHome(dsConfig.url
      ?: throw IllegalStateException("No database url: set ${prefix}.url (or ${envPrefix(prefix)}URL)"))

    log.info("connecting to database {}", dsConfig.url)

    if (dsConfig.username == null) {
      dsConfig.username = username
    }

    if (dsConfig.password == null) {
      dsConfig.password = password
    }

    if (maxConnections != -1) {
      dsConfig.maxConnections = maxConnections!!
    }

    val defaultDriver: String
    val migrationConfig = MigrationConfig()

    migrationConfig.load(p)

    val databaseUrl = dsConfig.url!!

    if (databaseUrl.contains("postgres")) {
      migrationConfig.migrationPath = "classpath:/dbmigration/postgres"
      migrationConfig.platform = "postgres"
      dsConfig.platform = "postgres"
      defaultDriver = "org.postgresql.Driver"
    } else if (databaseUrl.contains("mariadb")) {
      migrationConfig.migrationPath = "classpath:/dbmigration/mariadb"
      migrationConfig.platform = "mariadb"
      dsConfig.platform = "mariadb"
      defaultDriver = "org.mariadb.jdbc.Driver"
    } else if (databaseUrl.contains("mysql")) {
      migrationConfig.migrationPath = "classpath:/dbmigration/mysql"
      migrationConfig.platform = "mysql"
      dsConfig.platform = "mysql"
      defaultDriver = "com.mysql.cj.jdbc.Driver"
    } else if (databaseUrl.contains("sqlserver")) {
      migrationConfig.migrationPath = "classpath:/dbmigration/mssql"
      migrationConfig.platform = "sqlserver"
      dsConfig.platform = "sqlserver"
      defaultDriver = "com.microsoft.sqlserver.jdbc.SQLServerDriver"
    } else if (databaseUrl.contains("oracle")) {
      migrationConfig.migrationPath = "classpath:/dbmigration/oracle"
      migrationConfig.platform = "oracle"
      dsConfig.platform = "oracle"
      defaultDriver = "oracle.jdbc.OracleDriver"
    } else {
      migrationConfig.migrationPath = "classpath:/dbmigration/h2"
      migrationConfig.platform = "h2"
      dsConfig.platform = "h2"
      defaultDriver = "org.h2.Driver"
    }

    dsConfig.driver = defaultDriver

    if (dsConfig.maxConnections < 5 && dsConfig.waitTimeoutMillis < 4000) {
      log.warn("Max database connections < 5, increasing wait timeout to 4s")
      dsConfig.waitTimeoutMillis = 4000
    }

    return FeatureHubDatabaseSource(dsConfig, migrationConfig)
  }

  override fun configure(context: FeatureContext): Boolean {
    val dsMasterConfig = configureDataSource("db")

    val dsReplicaConfig = if (FallbackPropertyConfig.getConfig("db-replica.url") == null)
      null
    else
      configureDataSource("db-replica")

    val dbConfig = DatabaseConfig()

    if (enableChangesets!!) {
      dbConfig.changeLogPrepare = FeatureHubChangeLog()
      dbConfig.isChangeLogIncludeInserts = true
      dbConfig.isChangeLogAsync = true
    }

    dbConfig.databasePlatformName = dsMasterConfig.migrationConfig.platformName

    val pool = DataSourceFactory.create("generic", dsMasterConfig.dsConfig)

    if (runMigrations!!) {
      val runner = MigrationRunner(dsMasterConfig.migrationConfig)

      runner.run(pool)
    }

    dbConfig.isDefaultServer = true
    dbConfig.dataSource = pool
    dbConfig.add(UUIDIdGenerator())
    dbConfig.isRunMigration = false

    log.info("Database Master configured at {}", dsMasterConfig.dsConfig.url)

    if (dsReplicaConfig != null) {
      log.info("Database Read Replica configured at {}", dsReplicaConfig.dsConfig.url)
      dbConfig.readOnlyDataSource = DataSourceFactory.create("readOnly", dsReplicaConfig.dsConfig)
    }

    enhanceDbConfig(dbConfig)

    val database = DatabaseFactory.create(dbConfig)

    context.register(object : AbstractBinder() {
      override fun configure() {
        bind(database).to(Database::class.java).`in`(Singleton::class.java)
        bind(dsMasterConfig.dsConfig).to(DataSourceConfig::class.java).`in`(Singleton::class.java)
        bind(DatabaseHealthSource::class.java).to(HealthSource::class.java)
      }
    })

    context.register(object : ContainerLifecycleListener {
      override fun onStartup(container: Container?) {
      }

      override fun onReload(container: Container?) {
      }

      override fun onShutdown(container: Container?) {
        try {
          database.shutdown()
        } catch (ignored: Exception) {
        }
      }
    })

    return true
  }

  open fun enhanceDbConfig(config: DatabaseConfig) {

  }
}
