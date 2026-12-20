package io.featurehub.db.api.tokens

import spock.lang.Specification
import spock.lang.Unroll

/**
 * Values the database can't hold on every platform (Oracle stores '' as null, which the not null column refuses),
 * so they are checked here rather than through a stored token.
 */
class TokenScopesSpec extends Specification {
  @Unroll
  def "an empty or missing stored value '#stored' is read only"() {
    expect:
      TokenScopes.INSTANCE.parse(stored) == ['read'] as Set
    where:
      stored << ['', null, '   ', '\t']
  }
}
