@pat @notsaas
Feature: People can call the admin API with personal access tokens

  Personal access tokens are for scripts, CLIs and local tools. A token acts as the person who made it, with what
  their groups let them do, cut down to what its scopes allow: every token can read, and a change needs either the
  full scope or the task scope that covers it (feature values, features, groups, portfolios and applications). Only a
  login session can make or revoke a token, and an organisation can limit the scopes its tokens may hold.

  Any scenario can be run with a token instead of the login session: tag it @pat-full or @pat-read, or set
  E2E_PAT_SCOPE to full or read to run every scenario (except those tagged @session-only) that way.

  @pat-create @session-only
  Scenario: A new token is shown once, and after that only by name and hint
    Given I create a full access personal access token "kwong pastry"
    Then the personal access token "kwong pastry" was returned once, never to be cached
    And my personal access tokens include "kwong pastry" as full access, without its value
    And the personal access token "kwong pastry" describes itself
    And my login session is not a personal access token

  @pat-read-scope @session-only
  Scenario: A read only token can read everything the person can, and change nothing
    Given I create a new portfolio
    And I create an application
    And There is a new feature flag
    When I use a read only personal access token
    Then I can read the feature flag
    And I can check application strategies before saving them
    And I cannot change the feature flag, as the token is read only

  @pat-task-scopes @session-only
  Scenario: A token scoped to feature values can change them, and nothing else
    Given I create a new portfolio
    And I create an application
    And There is a new feature flag
    When I use a personal access token with the scopes "feature-values"
    Then I can read the feature flag
    And I can change the feature flag with this token
    And I cannot create an application, as the token needs the "portfolios-applications" scope

  @pat-allowed-scopes @session-only
  Scenario: An organisation can limit the scopes tokens may hold, suspending any that hold more
    Given I create a full access personal access token "kornaphat"
    And I create a personal access token "sethratanapong" with the scopes "features feature-values"
    When the organisation only allows tokens with the scopes "features feature-values"
    Then the token scopes offered allow only "features feature-values"
    And the personal access token "kornaphat" is refused as holding scopes the organisation doesn't allow
    And the personal access token "sethratanapong" can list portfolios
    And I cannot create a full access personal access token called "chago" because the organisation doesn't allow it
    When the organisation allows every token scope
    Then the personal access token "kornaphat" can list portfolios

  @pat-full-scope @session-only
  Scenario: A full access token can do what the person can, with the usual steps
    Given I use a full access personal access token
    And I create a new portfolio
    And I create an application
    And I create a service account and full permissions based on the application environments
    And I connect to the feature server
    And There is a new feature flag
    Then the feature flag is locked and off
    When I set the feature flag to on and unlocked
    Then the feature flag is unlocked and on

  @pat-no-tokens-from-tokens @session-only
  Scenario: No token can make or revoke a token, or create a person
    Given I create a full access personal access token "orm"
    Then the personal access token "orm" cannot make or revoke personal access tokens
    And the personal access token "orm" cannot create a person

  @pat-registrations @session-only
  Scenario: A token never sees the registration tokens of people who haven't registered
    Given there is a person who has not registered yet
    And I create a full access personal access token "omu"
    Then searching for people with the personal access token "omu" shows no registration tokens

  @pat-refused @session-only
  Scenario: Revoked, unknown and malformed tokens are refused
    Given I create a full access personal access token "juad"
    And the personal access token "juad" can list portfolios
    When I revoke the personal access token "juad"
    Then the personal access token "juad" is refused as unauthorised
    And a well formed personal access token nobody issued is refused
    And a personal access token with a bad checksum is refused

  @pat-limits @session-only
  Scenario: Token names must be unique and lifetimes at most a year
    Given I create a read only personal access token "tofu"
    Then I cannot create a personal access token called "TOFU" that expires in 30 days because the name is in use
    And I cannot create a personal access token called "char-siu" that expires in 400 days because the expiry is too far away
    And I cannot create a personal access token called " " that expires in 30 days because the name is empty

  @pat-expiring @session-only
  Scenario: Tokens about to expire can be found
    Given I create a read only personal access token "chago" that expires in 3 days
    And I create a read only personal access token "fiona" that expires in 60 days
    Then my personal access tokens expiring within 7 days are "chago"
    And the organisation's tokens expiring within 7 days include "chago" for me

  @pat-superuser @session-only
  Scenario: A superuser can see and revoke other people's tokens
    Given I create a new portfolio
    And I create a new group "isaan"
    And I create a new user "sirilak"
    And I add the user "sirilak" to the group "isaan"
    And I am the user "sirilak"
    And I create a full access personal access token "uni"
    And I create a read only personal access token "abu chicken"
    And I cannot look at other people's personal access tokens
    When I am the superuser
    Then the superuser can see the personal access token "uni" of "sirilak"
    And the organisation's tokens expiring within 31 days include "uni" for "sirilak"
    When the superuser revokes the personal access token "uni"
    Then the personal access token "uni" is refused as unauthorised
    And the personal access token "abu chicken" can list portfolios
    When the superuser revokes all the personal access tokens of "sirilak"
    Then the personal access token "abu chicken" is refused as unauthorised

  @pat-no-group @session-only
  Scenario: Someone in no group can't have a token, as it could do nothing
    Given I create a new user "khon kaen"
    And I am the user "khon kaen"
    Then I cannot create a personal access token called "isaan" that expires in 30 days because I am in no group

  @pat-deleted-person @session-only
  Scenario: A deleted person's tokens stop working
    Given I create a new portfolio
    And I create a new group "always wonder"
    And I create a new user "lingling"
    And I add the user "lingling" to the group "always wonder"
    And I am the user "lingling"
    And I create a full access personal access token "fwend"
    And the personal access token "fwend" can list portfolios
    When the superuser deletes the user "lingling"
    Then the personal access token "fwend" is refused as unauthorised

  @pat-switch @session-only
  Scenario: Turning tokens off for the organisation refuses every token until they are turned back on
    Given I create a full access personal access token "keep silent"
    When I turn personal access tokens off for the organisation
    Then the personal access token "keep silent" is refused as turned off
    And I cannot create a personal access token called "kornaphat" that expires in 30 days because tokens are turned off
    When I turn personal access tokens on for the organisation
    Then the personal access token "keep silent" can list portfolios
