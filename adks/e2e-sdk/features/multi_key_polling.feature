@multi-key-polling
Feature: An SDK can poll several API keys in one request

  An unchanged poll must be a 304. A 200 is the full set of features to an SDK, so a 200 without the features would
  remove them all.

  Background:
    Given I create a new portfolio
    And I create an application
    And There is a new feature flag
    And I create a new environment
    And I create a service account and full permissions based on the application environments

  Scenario Outline: An unchanged poll of two <evaluation> evaluated keys is a 304, and a change brings back both environments
    # the two environments then differ, so each has its own tag in the etag, and those must stay in key order
    Given I set the feature value to true
    When I poll the feature server with the <evaluation> evaluated keys of both environments
    Then the poll returns both environments in key order, each with the feature
    And polling again with the etag is not modified 5 times
    When I set the feature value to false
    Then polling with the etag returns both environments in key order, each with the feature
    And polling again with the etag is not modified 5 times

    Examples:
      | evaluation |
      | client     |
      | server     |
