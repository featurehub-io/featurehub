package io.featurehub.messaging.slack

import com.fasterxml.jackson.databind.ObjectMapper
import io.featurehub.messaging.model.FeatureMessagingOperation
import io.featurehub.messaging.model.FeatureMessagingUpdate
import io.featurehub.mr.model.FeatureVersion
import io.featurehub.messaging.model.MessagingChangeSource
import io.featurehub.messaging.model.MessagingChangeSourceAction
import io.featurehub.messaging.model.MessagingChangeSourceType
import io.featurehub.messaging.model.MessagingFeatureKeyUpdate
import io.featurehub.messaging.model.MessagingFeatureValueTypeUpdate
import io.featurehub.messaging.utils.FeatureMessageFormatterImpl
import io.featurehub.mr.model.FeatureValueType
import spock.lang.Specification

import java.time.OffsetDateTime
import java.time.ZoneOffset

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

  def "the default message says when the feature's key or type was changed"() {
    given: "a message about a feature whose key and type were both changed"
      def update = new FeatureMessagingUpdate()
        .featureName("Kwong Pastry").featureKey("KWONG_PASTRY").featureValueType(FeatureValueType.STRING)
        .environmentName("production").portfolioName("omu&co").appName("chago").whoUpdated("Orm Kornaphat")
        .whenUpdated(OffsetDateTime.of(2026, 12, 24, 1, 2, 3, 0, ZoneOffset.UTC))
        .operation(FeatureMessagingOperation.UPDATE)
        .version(new FeatureVersion().curr(4).prev(3))
        .featureKeyUpdated(new MessagingFeatureKeyUpdate().previous("LING_PASTRY").updated("KWONG_PASTRY"))
        .featureValueTypeUpdated(new MessagingFeatureValueTypeUpdate()
          .previous(FeatureValueType.BOOLEAN).updated(FeatureValueType.STRING))
      def formatter = new FeatureMessageFormatterImpl()
    when:
      def message = formatter.formatMessage(formatter.enhanceMessagingUpdateForHandlebars(update),
        SlackWebClient.DEFAULT_MESSAGE_FORMAT)
    then:
      message.contains("Feature key changed from `LING_PASTRY` to `KWONG_PASTRY`")
      message.contains("Feature type changed from `BOOLEAN` to `STRING`")
  }

  def "the default message says nothing about the key or type when neither was changed"() {
    given:
      def update = new FeatureMessagingUpdate()
        .featureName("Kwong Pastry").featureKey("KWONG_PASTRY").featureValueType(FeatureValueType.STRING)
        .environmentName("production").portfolioName("omu&co").appName("chago").whoUpdated("Orm Kornaphat")
        .whenUpdated(OffsetDateTime.of(2026, 12, 24, 1, 2, 3, 0, ZoneOffset.UTC))
        .operation(FeatureMessagingOperation.UPDATE)
        .version(new FeatureVersion().curr(4).prev(3))
      def formatter = new FeatureMessageFormatterImpl()
    when:
      def message = formatter.formatMessage(formatter.enhanceMessagingUpdateForHandlebars(update),
        SlackWebClient.DEFAULT_MESSAGE_FORMAT)
    then:
      !message.contains("Feature key changed")
      !message.contains("Feature type changed")
  }

  def "the default message says which scheduled rollout made the change: #expected"() {
    given:
      def update = new FeatureMessagingUpdate()
        .featureName("Kwong Pastry").featureKey("KWONG_PASTRY").featureValueType(FeatureValueType.STRING)
        .environmentName("production").portfolioName("omu&co").appName("chago").whoUpdated("Orm Kornaphat")
        .whenUpdated(OffsetDateTime.of(2026, 12, 24, 1, 2, 3, 0, ZoneOffset.UTC))
        .operation(FeatureMessagingOperation.UPDATE)
        .version(new FeatureVersion().curr(4).prev(3))
      if (action != null) {
        update.source(new MessagingChangeSource().type(MessagingChangeSourceType.SCHEDULED_ROLLOUT).id(UUID.randomUUID())
          .name("isaan ramp").action(action).step(step).of(6))
      }
      def formatter = new FeatureMessageFormatterImpl()
    when:
      def lines = formatter.formatMessage(formatter.enhanceMessagingUpdateForHandlebars(update),
        SlackWebClient.DEFAULT_MESSAGE_FORMAT).trim().readLines()
    then:
      lines[0] == "Feature *Kwong Pastry* (`KWONG_PASTRY`) in *production* was changed by *Orm Kornaphat* at 2026-12-24T01:02:03Z"
      lines[1] == expected
    where:
      action                                | step || expected
      null                                  | 0    || ""
      MessagingChangeSourceAction.STEP      | 3    || "By scheduled rollout *isaan ramp*, step 3 of 6"
      MessagingChangeSourceAction.STEP_BACK | 2    || "Scheduled rollout *isaan ramp* was stepped back to step 2 of 6"
      MessagingChangeSourceAction.STEP_BACK | 0    || "Scheduled rollout *isaan ramp* was stepped back to before its first step"
  }
}
