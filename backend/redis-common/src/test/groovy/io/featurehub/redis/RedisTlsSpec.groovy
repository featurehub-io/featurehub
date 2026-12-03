package io.featurehub.redis

import redis.clients.jedis.SslVerifyMode
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Path
import java.security.KeyStore

/**
 * Jedis 8 checks the server hostname by default and only takes a truststore. We keep verifying just the CA unless
 * tls.verify-hostname is set (managed Redis such as GCP Memorystore is reached by IP), and turn the PEM CA file into
 * an in-memory truststore.
 */
class RedisTlsSpec extends Specification {
  // a throwaway self-signed CA, CN=featurehub-redis-test-ca
  static final String CA_PEM = """\
-----BEGIN CERTIFICATE-----
MIIDCDCCAfCgAwIBAgIUH5fEbMah2cRAo0UZlcbx8eV0GvUwDQYJKoZIhvcNAQEL
BQAwIzEhMB8GA1UEAwwYZmVhdHVyZWh1Yi1yZWRpcy10ZXN0LWNhMCAXDTI2MTIw
MTA4MTQ0NFoYDzIxMjYxMTA3MDgxNDQ0WjAjMSEwHwYDVQQDDBhmZWF0dXJlaHVi
LXJlZGlzLXRlc3QtY2EwggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQDF
CfZbvAKsXiobAnr8WUl770g0JtbB253wvFKhux3FpwdkGrWodGZhCcu7TFaaj49i
Iy1jtFc+0jJ6uP/GiwQzpJqz0VG8lmjFzk2fceG6q+3ImBvJuxixQN4jr9hhJpSL
b1Tibx4wB5mRWkaYfhEw9KAA+bgMVnCYJDE2usxPtJ/Hz/FlFuY6RtxBuOalb21E
yxaZ7tQTgcjcpvjrORdF3GrFxBGBTWM/G3jNL4a58GmW4ypD1inluQ2CHuhfZ84r
86aQDV4TnQe7l3jTzqYMhPiMjYLM3jOZHeKaj5xML1ZsG8epcMkagknrpC+w10kJ
/D08Jk7X/FT9KGUmR+MDAgMBAAGjMjAwMB0GA1UdDgQWBBRwiSB6CX3cT9oENtFH
UsTkYdSKxzAPBgNVHRMBAf8EBTADAQH/MA0GCSqGSIb3DQEBCwUAA4IBAQAzpdIl
Gm9rcBc7bY1O1kNC8vbmc7xaxuS+3v5Wf+1GNTBl6kyvi1yZnhtJ5W/gew9kmC6Q
kFohLLI8MbWf3QUfH8l7WNFkYR/ai19pWadcwu5eL45tpeX60a+VTZ3b/XApPaHj
NqWeXVc1CpqXaN/5X99CxlO53FsTqvQfkrY2twBi+dQclN5SpyFxMKleokGwQzVI
iudJWh8pxNZ7fLESBT/3BQ5VMDu1OgtUBfPE1xW0IiSsLbZ2lXieRzLVGi/zbfSm
KADMn6aG2dDyLfYUBYwNRH6n6UcFCFd7A7x4hYeomWTuAFebF0h0l5l+tTalFGda
B9zo7MLs7eH7ckyM
-----END CERTIFICATE-----
"""

  @TempDir
  Path dir

  String caFile(String content = CA_PEM) {
    def f = dir.resolve("ca.pem")
    f.text = content
    return f.toString()
  }

  def "the PEM CA certificate becomes a PKCS12 truststore"() {
    when:
      def bytes = JedisFeatureHubRedis.pemTruststore(caFile(CA_PEM + CA_PEM))
      def ks = KeyStore.getInstance("PKCS12")
      ks.load(new ByteArrayInputStream(bytes), "featurehub-redis".toCharArray())
    then:
      ks.size() == 2
      ks.isCertificateEntry("redis-ca-0")
      ks.getCertificate("redis-ca-0").subjectX500Principal.name == "CN=featurehub-redis-test-ca"
  }

  def "a CA file with no certificates is reported straight away"() {
    when:
      JedisFeatureHubRedis.pemTruststore(caFile(""))
    then:
      thrown(Exception)
  }

  def "tls verifies the CA and only checks the hostname when asked (verify-hostname #verify)"() {
    given:
      def cfg = RedisConfig.parse("rediss://10.0.0.3:6378", null, null, null, null, null, null, null, caFile(), verify)
    when:
      def options = JedisFeatureHubRedis.sslOptions(cfg)
      def context = options.createSslContext()
    then:
      options.sslVerifyMode == mode
      options.sslParameters.endpointIdentificationAlgorithm == algorithm
      context != null
    where:
      verify | mode               | algorithm
      false  | SslVerifyMode.CA   | ""
      true   | SslVerifyMode.FULL | "HTTPS"
  }

  def "without a CA file the JVM's trusted CAs are used"() {
    given:
      def cfg = RedisConfig.parse("rediss://redis.example.com:6380", null, null, null, null, null, null, null, null)
    when:
      def options = JedisFeatureHubRedis.sslOptions(cfg)
    then:
      options.createSslContext() != null
      options.sslVerifyMode == SslVerifyMode.CA
  }

  def "the client configuration uses the tls options for rediss and none for redis"() {
    expect:
      JedisFeatureHubRedis.clientConfig(RedisConfig.parse("rediss://10.0.0.3:6378", null, null, null, null,
        null, null, null, caFile()), true).sslOptions != null
      JedisFeatureHubRedis.clientConfig(RedisConfig.parse("redis://10.0.0.3:6379", null, null, null, null,
        null, null, null, null), true).sslOptions == null
  }
}
