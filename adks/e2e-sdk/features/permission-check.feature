@allvariants @streamingvariants
Feature: Certain permission combinations should work as expected

  @portfolio-group
  Scenario: The group should be able to identify who is a superuser and who is not
    Given I create a new portfolio
    And I get the portfolio admin group
    And I create a new user
    And I assign the new user to the new group
    And I get the portfolio admin group
    And the superuser is in the group as a superuser
    And the superuser is in the group as a user
    And the user is in the group as a user
    And the user is not in the group as a superuser

  @delete-superuser-from-group
  Scenario: I add the superuser to the portfolio admin group and then remove them
    Given I create a new portfolio
    And I get the portfolio admin group
    Then I cannot delete the superuser from the group

  @set-value-and-retire
  Scenario Outline: Setting values and retiring them can be given to a group separately
    Given I create a new portfolio
    And I create an application
    And I create a new environment
    And I create a new group "kwong pastry"
    And I can assign roles "<roles>" to the group for the current environment
    And I create a new user "ormkorn"
    And I add the user "ormkorn" to the group "kwong pastry"
    And There is a feature flag with the key FEATURE_CHAR_SIU
    And I set the feature flag to unlocked and off
    When I am the user "ormkorn"
    Then I <set> set the feature flag to on with my permissions
    And I <retire> retire the feature flag with my permissions
    # so there is something to unretire, for someone who couldn't retire it
    When I am the superuser
    And I retire the feature flag
    And I am the user "ormkorn"
    Then I <retire> unretire the feature flag with my permissions

    Examples:
      | roles             | set    | retire |
      | read,set_value    | can    | cannot |
      | read,retire       | cannot | can    |
      | read,change_value | can    | can    |
      | read              | cannot | cannot |
