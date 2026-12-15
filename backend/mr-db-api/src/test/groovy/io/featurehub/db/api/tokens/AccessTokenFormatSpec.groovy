package io.featurehub.db.api.tokens

import spock.lang.Specification
import spock.lang.Unroll

class AccessTokenFormatSpec extends Specification {
  @Unroll
  def "a #kind token has its prefix, 43 random characters and a 6 character checksum"() {
    when:
      def token = AccessTokenFormat.INSTANCE.generate(kind)
      def parts = token.split('_')
    then:
      parts.length == 3
      parts[0] == kind.prefix
      parts[1].length() == 43
      parts[2].length() == 6
      token ==~ /[a-z]+_[0-9A-Za-z]{43}_[0-9A-Za-z]{6}/
      AccessTokenFormat.INSTANCE.isWellFormed(token, kind)
      AccessTokenKind.of(token) == kind
    where:
      kind << AccessTokenKind.values()
  }

  def "no two tokens are the same"() {
    when:
      def tokens = (1..1000).collect { AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL) } as Set
    then:
      tokens.size() == 1000
  }

  def "a token whose checksum doesn't match is not well formed"() {
    given:
      def token = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
      def body = token.split('_')[1]
      // change one character of the random part, keep the checksum
      def changed = body[0] == 'a' ? 'b' + body.substring(1) : 'a' + body.substring(1)
    expect:
      !AccessTokenFormat.INSTANCE.isWellFormed("fhp_${changed}_${token.split('_')[2]}".toString(), AccessTokenKind.PERSONAL)
  }

  @Unroll
  def "'#token' is not a well formed personal access token"() {
    expect:
      !AccessTokenFormat.INSTANCE.isWellFormed(token, AccessTokenKind.PERSONAL)
    where:
      token << [
        '',
        'fhp_',
        'fhp_abc_def',
        'lingling-kwong-session-token',
        'fhp_' + ('a' * 43),
        'fhp_' + ('a' * 43) + '_' + ('a' * 5),
        'fhp_' + ('a' * 42) + '-_' + ('a' * 6),
        'fhp_' + ('a' * 43) + '_' + ('a' * 6) + '_extra',
      ]
  }

  def "a token of one kind is not a well formed token of another"() {
    given:
      def scim = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.SCIM)
    expect:
      !AccessTokenFormat.INSTANCE.isWellFormed(scim, AccessTokenKind.PERSONAL)
  }

  @Unroll
  def "the kind of '#token' is #kind"() {
    expect:
      AccessTokenKind.of(token) == kind
    where:
      token                  | kind
      'fhp_x_y'              | AccessTokenKind.PERSONAL
      'fhm_x_y'              | AccessTokenKind.MCP
      'fhmr_x_y'             | AccessTokenKind.MCP_REFRESH
      'fhs_x_y'              | AccessTokenKind.SCIM
      'ormkornsessiontoken'  | null
      'fhx_x_y'              | null
      '_fhp'                 | null
  }

  def "the hash is the hex SHA-256 of the whole token"() {
    expect:
      AccessTokenFormat.INSTANCE.hash('always-wonder') ==
        java.security.MessageDigest.getInstance('SHA-256').digest('always-wonder'.bytes).encodeHex().toString()
      AccessTokenFormat.INSTANCE.hash('keep-silent').length() == 64
  }

  def "the hint shows the prefix and last 4 characters"() {
    given:
      def token = AccessTokenFormat.INSTANCE.generate(AccessTokenKind.PERSONAL)
    expect:
      AccessTokenFormat.INSTANCE.hint(token) == "fhp_…${token.substring(token.length() - 4)}"
      AccessTokenFormat.INSTANCE.hint(token).length() <= 12
  }
}
