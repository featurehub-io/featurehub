package io.featurehub.db.api

import io.featurehub.db.FilterOptType
import spock.lang.Specification

class OptsSpec extends Specification {
  UUID lingApp = UUID.randomUUID()
  UUID ormApp = UUID.randomUUID()

  def "minus keeps the filters"() {
    given:
      def opts = Opts.opts(FillOpts.Features, FillOpts.Environments).add(FilterOptType.Application, lingApp)
    when:
      def less = opts.minus(FillOpts.Features)
    then:
      !less.contains(FillOpts.Features)
      less.contains(FillOpts.Environments)
      less.contains(FilterOptType.Application)
      less.id(FilterOptType.Application) == lingApp
  }

  def "minus makes a copy, so changing it leaves the original alone"() {
    given:
      def opts = Opts.opts(FillOpts.Features).add(FilterOptType.Application, lingApp)
    when:
      def less = opts.minus(FillOpts.Features)
      less.add(FillOpts.Environments)
    then:
      opts.contains(FillOpts.Features)
      !opts.contains(FillOpts.Environments)
  }

  def "minus on empty opts gives empty opts"() {
    expect:
      Opts.empty().minus(FillOpts.Features) == Opts.empty()
  }

  def "opts filtering on different applications are not equal"() {
    given:
      def ling = Opts.opts(FillOpts.Features).add(FilterOptType.Application, lingApp)
      def orm = Opts.opts(FillOpts.Features).add(FilterOptType.Application, ormApp)
    expect:
      ling != orm
      ling != Opts.opts(FillOpts.Features)
  }

  def "opts with the same options and filters are equal and hash the same"() {
    given:
      def a = Opts.opts(FillOpts.Features).add(FilterOptType.Application, lingApp)
      def b = Opts.opts(FillOpts.Features).add(FilterOptType.Application, lingApp)
    expect:
      a == b
      a.hashCode() == b.hashCode()
  }

  def "no options and an empty set of options are equal"() {
    expect:
      Opts.empty() == Opts.opts()
      Opts.empty().hashCode() == Opts.opts().hashCode()
  }
}
