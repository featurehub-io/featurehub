@sse-last-event-id @needs-sse
Feature: An SSE client's Last-Event-ID is only honoured when it declares sdk_version 2 or later

  An SSE client that reconnects sends the id of the last event it saw as its Last-Event-ID. Older SDKs either send
  no sdk_version or sdk_version 1, and expect every reconnection to send them all of the features again, so Edge
  ignores their Last-Event-ID. An SDK declaring sdk_version 2 or later already has the features that id stands for,
  so when nothing has changed Edge sends it none, only the changes that come after.

  Background:
    Given I create a new portfolio
    And I create an application
    And There is a new feature flag
    And I create a service account and full permissions based on the application environments

  Scenario: A reconnection with the last event id is sent all of the features with no sdk_version or sdk_version 1, and none at sdk_version 2
    Given I set the feature value to true
    When I open the SSE feature stream with no sdk version
    Then the SSE stream sends all of the features, with the feature value true
    When I close the SSE stream, keeping the event id of its features
    And I open the SSE feature stream with no sdk version and the last event id
    Then the SSE stream sends all of the features, with the feature value true
    When I close the SSE stream, keeping the event id of its features
    And I open the SSE feature stream with sdk version "1" and the last event id
    Then the SSE stream sends all of the features, with the feature value true
    When I close the SSE stream, keeping the event id of its features
    And I open the SSE feature stream with sdk version "2" and the last event id
    Then the SSE stream sends no features for 3 seconds
    When I set the feature value to false
    Then the SSE stream sends the feature with the value false
    And I close the SSE stream
