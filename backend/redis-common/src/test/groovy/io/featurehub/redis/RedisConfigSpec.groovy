package io.featurehub.redis

import spock.lang.Specification

class RedisConfigSpec extends Specification {
  def "a simple url parses as standalone with defaults"() {
    when:
      def cfg = RedisConfig.parse("redis://localhost:6380", null, null, null, null, null, null, null, null)
    then:
      !cfg.tls
      cfg.hosts == [new RedisHost("localhost", 6380)]
      cfg.mode == RedisMode.STANDALONE
      cfg.username == null
      cfg.password == null
      cfg.database == 0
      cfg.keyPrefix == "featurehub"
      cfg.connectTimeoutMs == 2000
  }

  def "an auth-string-only url (managed redis style) puts the value in the password"() {
    when:
      def cfg = RedisConfig.parse("rediss://s3cr%40t@10.0.0.3:6378/2", null, null, null, null, "acme", null, null, null)
    then:
      cfg.tls
      cfg.username == null
      cfg.password == 's3cr@t'
      cfg.database == 2
      cfg.hosts == [new RedisHost("10.0.0.3", 6378)]
      cfg.keyPrefix == 'acme'
  }

  def "user and password are parsed and explicit config overrides the url"() {
    when:
      def cfg = RedisConfig.parse("redis://fred:pw@host", null, null, "override", null, null, null, null, null)
    then:
      cfg.username == 'fred'
      cfg.password == 'override'
      cfg.hosts == [new RedisHost("host", 6379)]
  }

  def "the password is never in toString"() {
    when:
      def cfg = RedisConfig.parse("redis://fred:topsecret@host", null, null, null, null, null, null, null, null)
    then:
      !cfg.toString().contains("topsecret")
  }

  def "cluster mode allows multiple hosts, standalone does not"() {
    when:
      def cfg = RedisConfig.parse("redis://a:1,b:2", "cluster", null, null, null, null, null, null, null)
    then:
      cfg.mode == RedisMode.CLUSTER
      cfg.hosts.size() == 2
    when:
      RedisConfig.parse("redis://a:1,b:2", null, null, null, null, null, null, null, null)
    then:
      thrown(IllegalArgumentException)
  }

  def "sentinel mode requires a master"() {
    when:
      RedisConfig.parse("redis://a:26379", "sentinel", null, null, null, null, null, null, null)
    then:
      thrown(IllegalArgumentException)
  }

  def "bad schemes are rejected"() {
    when:
      RedisConfig.parse("http://a:1", null, null, null, null, null, null, null, null)
    then:
      thrown(IllegalArgumentException)
  }

  def "keys use a hash tag prefix and ids round trip"() {
    given:
      def keys = new RedisKeys("acme")
      def id = UUID.randomUUID()
    expect:
      keys.environment(id) == "{acme}:env:${id}".toString()
      keys.serviceAccountKey("abc*def") == "{acme}:sakey:abc*def"
      keys.environmentIdFromKey(keys.environment(id)) == id
      keys.serviceAccountIdFromKey(keys.serviceAccount(id)) == id
      keys.environmentIdFromKey(keys.serviceAccount(id)) == null
      keys.environmentIdFromKey("{acme}:env:not-a-uuid") == null
      keys.environmentPattern == "{acme}:env:*"
  }

  def "hostnames with underscores (docker-compose service names), IPv6 and default ports are accepted"() {
    expect:
      RedisConfig.parse(url, null, null, null, null, null, null, null, null).hosts == hosts
    where:
      url                                   | hosts
      "redis://redis_cache:6379"            | [new RedisHost("redis_cache", 6379)]
      "redis://redis_cache"                 | [new RedisHost("redis_cache", 6379)]
      "rediss://pw@my_redis.local:6380/1"   | [new RedisHost("my_redis.local", 6380)]
      "redis://[::1]:6390"                  | [new RedisHost("::1", 6390)]
      "redis://[fe80::1]"                   | [new RedisHost("fe80::1", 6379)]
  }

  def "invalid hosts and ports are rejected"() {
    when:
      RedisConfig.parse(url, null, null, null, null, null, null, null, null)
    then:
      thrown(IllegalArgumentException)
    where:
      url << ["redis://host:notaport", "redis://host:0", "redis://host:70000", "redis://::1:6379", "redis://[::1]x", "redis://:6379"]
  }

  def "loadOrDisable turns invalid configuration (#name=#value) into disabled instead of failing"() {
    given:
      System.setProperty("badcfg.redis.url", "redis://localhost:6379")
      System.setProperty("badcfg.redis." + name, value)
    when:
      RedisConfig.load("badcfg.redis")
    then:
      thrown(IllegalArgumentException)
    expect:
      RedisConfig.loadOrDisable("badcfg.redis") == null
    cleanup:
      System.clearProperty("badcfg.redis.url")
      System.clearProperty("badcfg.redis." + name)
    where:
      name                 | value
      "url"                | "http://localhost"
      "url"                | "redis://localhost:notaport"
      "mode"               | "galaxy"
      "connect-timeout-ms" | "abc"
  }

  def "loadOrDisable still loads a valid configuration"() {
    given:
      System.setProperty("goodcfg.redis.url", "redis://localhost:6390")
    expect:
      RedisConfig.loadOrDisable("goodcfg.redis").hosts == [new RedisHost("localhost", 6390)]
    cleanup:
      System.clearProperty("goodcfg.redis.url")
  }

  def "a numeric setting that is not a number (#value) uses the default"() {
    given:
      if (value != null) System.setProperty("numcfg.setting", value)
    expect:
      RedisConfig.longSetting("numcfg.setting", 42) == expected
      RedisConfig.intSetting("numcfg.setting", 42) == (int) expected
    cleanup:
      System.clearProperty("numcfg.setting")
    where:
      value  | expected
      null   | 42
      ""     | 42
      "abc"  | 42
      " 17 " | 17
  }

  def "hostname verification is off unless tls.verify-hostname is true"() {
    when:
      def cfg = RedisConfig.loadFrom("redis", { String k -> props[k] } as kotlin.jvm.functions.Function1<String, String>)
    then:
      cfg.verifyHostname == expected
    where:
      props                                                                        | expected
      ['redis.url': 'rediss://10.0.0.3:6378']                                      | false
      ['redis.url': 'rediss://10.0.0.3:6378', 'redis.tls.verify-hostname': 'TRUE'] | true
      ['redis.url': 'rediss://10.0.0.3:6378', 'redis.tls.verify-hostname': 'false'] | false
  }

  def "dacha2.redis falls back to redis for tls.verify-hostname"() {
    when:
      def cfg = RedisConfig.loadFrom("dacha2.redis", { String k ->
        ['dacha2.redis.url': 'rediss://redis.example.com:6380', 'redis.tls.verify-hostname': 'true'][k]
      } as kotlin.jvm.functions.Function1<String, String>)
    then:
      cfg.verifyHostname
  }

  def "a tls.verify-hostname that is not true or false is a configuration error"() {
    when:
      RedisConfig.loadFrom("redis", { String k ->
        ['redis.url': 'rediss://10.0.0.3:6378', 'redis.tls.verify-hostname': 'yes'][k]
      } as kotlin.jvm.functions.Function1<String, String>)
    then:
      def e = thrown(IllegalArgumentException)
      e.message.contains('redis.tls.verify-hostname')
  }
}
