# These make scheduled rollouts to look at in the Admin UI, and leave them there. See "Scheduled rollouts" in README.adoc.
@demo-scheduled-rollouts
Feature: Scheduled rollouts to look at in the Admin UI

  Background:
    Given I am logged in and have a person configured

  Scenario: Scheduled rollouts that haven't started
    Given I create a portfolio to look at called "Rollouts to come"
    And I create an application "Kwong Pastry"
    And it has these features
      | feature         | name                | type    | value        | from        | strategy          | percentage | serves     | locked |
      | EGG_TARTS       | Egg tarts           | BOOLEAN | false        | feature     | Isaan             | 5          | true       | no     |
      | SHOP_NAME       | Shop name           | STRING  | Kwong Pastry | application | Khon Kaen         | 10         | Omu & Co   | no     |
      | ORDER_LIMIT     | Order limit         | NUMBER  | 10           | portfolio   | Regular customers | 20         | 25         | yes    |
      | LOYALTY_CARD    | Loyalty card        | JSON    | {"stamps":0} | group       | Tofu club         | 50         | {"stamps":1} | no   |
    When I draft the scheduled rollout "Open in Isaan" of
      | feature   | changes    | day 1 | day 2 | day 3 |
      | EGG_TARTS | percentage | 25    | 50    | 100   |
    And I draft the scheduled rollout "New shop name" of
      | feature      | changes       | day 1        | day 2            | day 3        |
      | SHOP_NAME    | percentage    | 25           | 50               | 100          |
      | SHOP_NAME    | default value |              |                  | Omu & Co     |
      | LOYALTY_CARD | value         | {"stamps":2} |                  | {"stamps":5} |
    And I enable the rollout
    And I draft the scheduled rollout "Bigger orders" of
      | feature     | changes    | day 1 | day 2 | day 3 |
      | ORDER_LIMIT | percentage | 40    | 60    | 100   |
      | ORDER_LIMIT | value      |       | 30    | 50    |
    And I enable the rollout
    Then the environment's scheduled rollouts are
      | name          | status    |
      | Open in Isaan | DRAFT     |
      | New shop name | SCHEDULED |
      | Bigger orders | SCHEDULED |

  @needs-tick-now
  Scenario: Scheduled rollouts at every stage
    Given I create a portfolio to look at called "Rollouts at every stage"
    And I create an application "Kwong Pastry"
    And it has these features
      | feature         | name                | type    | value        | from        | strategy          | percentage | serves     | locked |
      | EGG_TARTS       | Egg tarts           | BOOLEAN | false        | feature     | Isaan             | 5          | true       | no     |
      | SHOP_NAME       | Shop name           | STRING  | Kwong Pastry | application | Khon Kaen         | 10         | Omu & Co   | no     |
      | ORDER_LIMIT     | Order limit         | NUMBER  | 10           | portfolio   | Regular customers | 20         | 25         | yes    |
      | LOYALTY_CARD    | Loyalty card        | JSON    | {"stamps":0} | group       | Tofu club         | 50         | {"stamps":1} | no   |
      | DELIVERY        | Delivery            | BOOLEAN | false        | feature     | Nearby            | 10         | true       | no     |
      | OPENING_HOURS   | Opening hours       | STRING  | 9 to 5       | feature     | Early birds       | 10         | 7 to 5     | no     |
      | PAY_BY_PHONE    | Pay by phone        | BOOLEAN | false        | feature     | Uni students      | 10         | true       | no     |
      | MENU_COLOUR     | Menu colour         | STRING  | blue         | feature     | Fwend             | 10         | orange     | no     |
      | CHAR_SIU        | Char siu buns       | BOOLEAN | false        | feature     | Weekend customers | 10         | true       | no     |
      | GIFT_CARDS      | Gift cards          | BOOLEAN | false        | feature     | Juad              | 10         | true       | no     |
      | NEWSLETTER      | Newsletter          | STRING  | monthly      | feature     | Always Wonder     | 10         | weekly     | no     |
    When I draft the scheduled rollout "Draft: open in Isaan" of
      | feature   | changes    | day 1 | day 2 | day 3 |
      | EGG_TARTS | percentage | 25    | 50    | 100   |

    When I draft the scheduled rollout "Scheduled: new shop name" of
      | feature   | changes       | day 1 | day 2 | day 3    |
      | SHOP_NAME | percentage    | 25    | 50    | 100      |
      | SHOP_NAME | default value |       |       | Omu & Co |
    And I enable the rollout

    When I draft the scheduled rollout "Running: bigger orders" of
      | feature      | changes    | day 1        | day 2 | day 3        |
      | ORDER_LIMIT  | percentage | 40           | 60    | 100          |
      | ORDER_LIMIT  | value      |              | 30    | 50           |
      | LOYALTY_CARD | value      | {"stamps":2} |       | {"stamps":5} |
    And I enable the rollout
    And the next point of the rollout is reached
    Then the rollout is "RUNNING"

    When I draft the scheduled rollout "Problem: delivery is locked" of
      | feature  | changes    | day 1 | day 2 | day 3 |
      | DELIVERY | percentage | 25    | 50    | 100   |
    And I enable the rollout
    And the next point of the rollout is reached
    And someone locks "DELIVERY"
    And the next point of the rollout is reached
    Then the rollout has the problem "TARGET_LOCKED"

    When I draft the scheduled rollout "Problem: opening hours lost its strategy" of
      | feature       | changes       | day 1 | day 2 | day 3  |
      | OPENING_HOURS | percentage    | 25    | 50    | 100    |
      | OPENING_HOURS | default value |       |       | 7 to 5 |
    And I enable the rollout
    And the next point of the rollout is reached
    And someone removes the strategy from "OPENING_HOURS"
    And the next point of the rollout is reached
    Then the rollout has the problem "TARGET_ORPHANED"

    When I draft the scheduled rollout "Paused: pay by phone" of
      | feature      | changes    | day 1 | day 2 | day 3 |
      | PAY_BY_PHONE | percentage | 25    | 50    | 100   |
    And I enable the rollout
    And the next point of the rollout is reached
    And I pause the rollout
    Then the rollout is "PAUSED"

    When I draft the scheduled rollout "Stepped back: menu colour" of
      | feature     | changes    | day 1 | day 2 | day 3 |
      | MENU_COLOUR | percentage | 25    | 50    | 100   |
      | MENU_COLOUR | value      |       | red   |       |
    And I enable the rollout
    And the next point of the rollout is reached
    And the next point of the rollout is reached
    And I pause the rollout
    And I step the rollout back to point 1
    Then the rollout is "PAUSED"

    When I draft the scheduled rollout "Completed: char siu buns" of
      | feature  | changes       | day 1 | day 2 | day 3 |
      | CHAR_SIU | percentage    | 25    | 50    | 100   |
      | CHAR_SIU | default value |       |       | true  |
    And I enable the rollout
    And the next point of the rollout is reached
    And the next point of the rollout is reached
    And the next point of the rollout is reached
    Then the rollout is "COMPLETED"

    When I draft the scheduled rollout "Cancelled: gift cards" of
      | feature    | changes    | day 1 | day 2 | day 3 |
      | GIFT_CARDS | percentage | 25    | 50    | 100   |
    And I enable the rollout
    And the next point of the rollout is reached
    And I cancel the rollout
    Then the rollout is "CANCELLED"

    When I draft the scheduled rollout "Archived: newsletter" of
      | feature    | changes    | day 1 | day 2 | day 3 |
      | NEWSLETTER | percentage | 25    | 50    | 100   |
    And I enable the rollout
    And the next point of the rollout is reached
    And I cancel the rollout
    And I archive the rollout

    Then the environment's scheduled rollouts are
      | name                                     | status    |
      | Draft: open in Isaan                     | DRAFT     |
      | Scheduled: new shop name                 | SCHEDULED |
      | Running: bigger orders                   | RUNNING   |
      | Problem: delivery is locked              | RUNNING   |
      | Problem: opening hours lost its strategy | RUNNING   |
      | Paused: pay by phone                     | PAUSED    |
      | Stepped back: menu colour                | PAUSED    |
      | Completed: char siu buns                 | COMPLETED |
      | Cancelled: gift cards                    | CANCELLED |
      | Archived: newsletter                     | CANCELLED |
