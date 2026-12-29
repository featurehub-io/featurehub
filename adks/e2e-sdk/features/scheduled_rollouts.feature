@scheduled-rollout @streamingvariants @needs-webserver @needs-sse @needs-tick-now
Feature: Scheduled rollouts change feature values at set times

  Background:
    Given I am logged in and have a person configured
    And I create a new portfolio
    And I create an application
    And I update the system config for Slack delivery to external source
    And I update the environment for Slack
    And there is a feature "pastry" with the value "plain" and a strategy "isaan" serving "tofu" at 10 percent
    And there is a feature "topping" with the value "none" and the application strategy "khon-kaen" serving "char-siu" at 10 percent
    And I create a service account and full permissions based on the application environments
    And I connect to the feature server

  @notsaas
  Scenario: A ramp over two feature values is seen by SDKs, stepped back, changed and finished
    Given I clear cloud events
    And I schedule and enable a rollout "kwong ramp" of
      | feature | strategy  | 1  | 2  | 3   | value at 3 |
      | pastry  | isaan     | 30 | 60 | 100 | glazed     |
      | topping | khon-kaen | 30 | 60 | 100 |            |
    Then the SDKs see "pastry" as "plain" with "isaan" at 10 percent
    When the next point of the rollout is reached
    Then the rollout is "RUNNING"
    And the SDKs see "pastry" as "plain" with "isaan" at 30 percent
    And the SDKs see "topping" as "none" with "khon-kaen" at 30 percent
    And a message says that step 1 of 3 of the rollout changed "pastry"
    # someone changing a value in the middle of it doesn't get in its way, and it doesn't undo what they did
    When I change the value of "topping" to "uni"
    And the next point of the rollout is reached
    Then the SDKs see "pastry" as "plain" with "isaan" at 60 percent
    And the SDKs see "topping" as "uni" with "khon-kaen" at 60 percent
    # nor does stepping it back, even if what they changed is something the rollout changes too
    When I change the percentage of "topping" to 55
    And I clear cloud events
    And I pause the rollout
    And I step the rollout back to point 1
    Then the rollout is "PAUSED"
    And the SDKs see "pastry" as "plain" with "isaan" at 30 percent
    And the SDKs see "topping" as "uni" with "khon-kaen" at 55 percent
    And a message says that the rollout was stepped back to step 1 of 3, changing "pastry"
    When I change the percentage of the rollout's point 2 to 45 and resume it
    And the next point of the rollout is reached
    Then the SDKs see "pastry" as "plain" with "isaan" at 45 percent
    And the SDKs see "topping" as "uni" with "khon-kaen" at 45 percent
    When the next point of the rollout is reached
    Then the rollout is "COMPLETED"
    And the SDKs see "pastry" as "glazed" with "isaan" at 100 percent
    And the SDKs see "topping" as "uni" with "khon-kaen" at 100 percent
