package io.featurehub.jersey

import kotlin.jvm.functions.Function1
import spock.lang.Specification
import spock.lang.Unroll

class AdminAppWebAssetLocationSpec extends Specification {
  @Unroll
  def "an install set to #configured, which #is there, serves #served"() {
    given:
      def exists = { String folder -> there } as Function1<String, Boolean>
    expect:
      AdminAppStaticHttpHandler.@Companion.webAssetLocation$common_web(configured, exists) == served
    where:
      configured                | there || served
      "/var/www/html"           | true  || "/var/www/html"
      "/var/www/html/intranet"  | false || "/var/www/html"
      "/var/www/html/intranet/" | false || "/var/www/html"
      // someone's own image can still have a folder of that name
      "/var/www/html/intranet"  | true  || "/var/www/html/intranet"
      // any other folder that isn't there is a mistake to report, not to hide
      "/var/www/kwong-pastry"   | false || "/var/www/kwong-pastry"

      is = there ? "is" : "isn't"
  }
}
