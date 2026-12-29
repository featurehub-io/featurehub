Feature: Service accounts have expected permissions and operation

  @ApiKeys
  Scenario: Normal users can see expected API keys
    Given I create a new portfolio
    And I create an application
    And I create a new environment
    And I create a service account with named permissions "read,extended_data" with current environment
    When I ask for api keys for the application for superuser
    Then the current environment api keys are visible for superuser
    When I create a new normal group
    And I can assign roles "read,extended_data" to the group for the current environment
    And I create a new user
    And I assign the new user to the new group
    And I ask for api keys for the application for new user
    Then the current environment api keys are visible for user


  @set-value-and-retire
  Scenario Outline: The Test SDK updates a value only when its service account can set values
    Given I create a new portfolio
    And I create an application
    And I create a service account with named permissions "<roles>" with current environment
    And I connect to the feature server
    And There is a feature flag with the key FEATURE_TOFU
    And I set the feature flag to unlocked and off
    Then the feature flag is unlocked and off
    When I <use> use the Test SDK to turn feature FEATURE_TOFU on
    Then the feature flag is unlocked and <value>

    Examples:
      | roles                        | use    | value |
      | read,lock,unlock,set_value   | can    | on    |
      | read,lock,unlock,retire      | cannot | off   |
