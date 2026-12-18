package io.featurehub.mr.auth

import spock.lang.Specification

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class RateLimiterSpec extends Specification {
  Instant start = Instant.parse('2026-12-17T10:00:00Z')

  def "a bucket allows its limit, then refills over the minute"() {
    given:
      def limiter = new RateLimiter(60, 100, Clock.fixed(start, ZoneOffset.UTC))
    when:
      def allowed = (1..60).count { limiter.acquire('lingling') == 0 }
      def wait = limiter.acquire('lingling')
      limiter.clock = Clock.fixed(start.plusSeconds(1), ZoneOffset.UTC)
    then:
      allowed == 60
      wait == 1
      limiter.acquire('lingling') == 0
      limiter.acquire('lingling') == 1
  }

  def "the number of buckets stays bounded: full ones are dropped, and when none can be, a new key isn't limited"() {
    given:
      def limiter = new RateLimiter(1, 2, Clock.fixed(start, ZoneOffset.UTC))
    when: "two keys use up their buckets"
      limiter.acquire('orm')
      limiter.acquire('ling')
    then: "a third isn't limited, and gets no bucket"
      limiter.acquire('tofu') == 0
      limiter.acquire('tofu') == 0
      limiter.size() == 2
    when: "a minute later the full buckets are dropped for new keys"
      limiter.clock = Clock.fixed(start.plusSeconds(60), ZoneOffset.UTC)
      limiter.acquire('chago')
    then:
      limiter.size() == 1
  }

  def "when every bucket is in use, a scan that frees nothing isn't tried again for a second"() {
    given: "two keys that have used up their buckets, and won't refill within the test"
      def limiter = new RateLimiter(60, 2, Clock.fixed(start, ZoneOffset.UTC))
      60.times { limiter.acquire('orm'); limiter.acquire('ling') }
    when: "new keys keep arriving"
      (1..50).each { limiter.acquire("juad-${it}".toString()) }
    then: "only the first scanned"
      limiter.scans == 1
      limiter.size() == 2
    when: "a second and a half later, no bucket is full yet"
      limiter.clock = Clock.fixed(start.plusMillis(1500), ZoneOffset.UTC)
      (1..50).each { limiter.acquire("uni-${it}".toString()) }
    then: "it scans once more"
      limiter.scans == 2
    when: "a minute after that every bucket has refilled"
      limiter.clock = Clock.fixed(start.plusSeconds(62), ZoneOffset.UTC)
      limiter.acquire('fwend')
    then: "the full ones are dropped and the new key gets a bucket"
      limiter.scans == 3
      limiter.size() == 1
  }

  def "a request whose bucket is dropped before it is charged charges the bucket that replaced it"() {
    given: "kwong and orm have used their one request, and a minute later both buckets are full again"
      def limiter = new RateLimiter(1, 2, Clock.fixed(start, ZoneOffset.UTC))
      limiter.acquire('kwong')
      limiter.acquire('orm')
      limiter.clock = Clock.fixed(start.plusSeconds(60), ZoneOffset.UTC)
    and: "a request for a new key drops them both between kwong's request finding its bucket and charging it"
      def raced = false
      limiter.afterLookup = { key ->
        if (key == 'kwong' && !raced) {
          raced = true
          limiter.acquire('chago')
        }
      }
    when:
      def first = limiter.acquire('kwong')
      def second = limiter.acquire('kwong')
    then:
      raced
      first == 0
      second > 0
  }

  def "a limit of 0 or less is no limit"() {
    expect:
      (1..1000).every { new RateLimiter(0).acquire('juad') == 0 }
  }
}
