package io.featurehub.messaging.slack

import com.fasterxml.jackson.databind.ObjectMapper
import spock.lang.Specification

class SlackWebClientSpec extends Specification {
  def mapper = new ObjectMapper()

  def "the message body is valid JSON that carries the message exactly, whatever it contains"() {
    when:
      def body = SlackWebClient.slackMessageBody(message, channel)
      def parsed = mapper.readValue(body, Map)
    then:
      parsed.keySet() == ["channel", "blocks"] as Set
      parsed.channel == channel
      parsed.blocks.size() == 1
      parsed.blocks[0].type == "section"
      parsed.blocks[0].text.type == "mrkdwn"
      parsed.blocks[0].text.text == message
    where:
      message                                              | channel
      'Default value now `kwong pastry`'                   | "#releases"
      'a value ending in a backslash \\'                   | "#releases"
      'quotes "inside" and \\" escaped quotes'             | "#rel\"eases"
      'several\nlines\r\nand\ttabs'                        | "#releases"
      'a control character \u0001 and \u001f'              | "#releases"
      'ลิงลิง 鄺玲玲 and an emoji 🥟'                         | "#ชาโก"
      '", "channel": "#somewhere-else'                     | "#releases"
  }

  def "the organisation's own message format is used when it has one"() {
    expect:
      SlackWebClient.messageFormat(["slack.messageFormat": "Feature {{fName}} changed by orm"]) ==
        "Feature {{fName}} changed by orm"
  }

  def "the default message format is used when the organisation has none, or a blank one"() {
    expect:
      SlackWebClient.messageFormat(info) == SlackWebClient.DEFAULT_MESSAGE_FORMAT
    where:
      info << [[:], ["slack.messageFormat": ""], ["slack.messageFormat": "   "], ["slack.channel": "#releases"]]
  }
}
