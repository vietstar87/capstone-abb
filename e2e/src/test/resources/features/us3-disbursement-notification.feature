@NT-7 @NT-8 @BR-15 @BR-16 @BR-11
Feature: US3 - Approved loans are disbursed (simulated) and the customer is notified once per outcome

  Scenario Outline: Disbursement succeeds for an approved loan in band <band>
    Given customer "an" owns a fresh Keycloak account
    And officer "binh" owns a fresh Keycloak account
    When "an" submits a loan application of <amount> VND over <term> months with monthly income <income> VND
    Then officer "binh" sees the loan of "an" in the approval queue with band "<band>" and a consistent score
    When officer "binh" approves the loan of "an"
    Then the last call of "binh" answers 200
    And the loan of "an" reaches status "APPROVED" within 60 seconds
    And the disbursement of the loan of "an" reaches status "SUCCEEDED" within 60 seconds
    And the disbursement of the loan of "an" is flagged as simulated and carries the approved amount
    And the loan of "an" ends with exactly one "APPROVED" notification
    And the loan of "an" ends with exactly one "DISBURSED" notification
    And the loan of "an" has no "DISBURSEMENT_COMPENSATED" notification
    And the notifications of the loan of "an" are all flagged as simulated
    And the loan of "an" is still APPROVED after the disbursement outcome

    Examples:
      | band          | amount    | term | income   |
      | ELIGIBLE      | 100000000 | 24   | 20000000 |
      | MANUAL_REVIEW | 300000000 | 24   | 20000000 |
      | NOT_ELIGIBLE  | 500000000 | 48   | 5000000  |

  Scenario: A forced disbursement failure is compensated, notified once and leaves the loan APPROVED
    Given customer "chi" owns a fresh Keycloak account
    And officer "dung" owns a fresh Keycloak account
    When "chi" submits a loan application of 100000666 VND over 24 months with monthly income 20000000 VND
    And officer "dung" approves the loan of "chi"
    Then the loan of "chi" reaches status "APPROVED" within 60 seconds
    And the disbursement of the loan of "chi" reaches status "COMPENSATED" within 60 seconds
    And the loan of "chi" ends with exactly one "DISBURSEMENT_COMPENSATED" notification
    And the loan of "chi" has no "DISBURSED" notification
    And the loan of "chi" is still APPROVED after the disbursement outcome

  Scenario: Replaying the disbursement events does not duplicate the compensation or its notification
    Given customer "em" owns a fresh Keycloak account
    And officer "giang" owns a fresh Keycloak account
    When "em" submits a loan application of 100000666 VND over 24 months with monthly income 20000000 VND
    And officer "giang" approves the loan of "em"
    And the disbursement of the loan of "em" reaches status "COMPENSATED" within 60 seconds
    And the loan of "em" ends with exactly one "DISBURSEMENT_COMPENSATED" notification
    And the original record of the loan of "em" on topic "disbursements" is read back and resent twice
    Then the loan of "em" ends with exactly one "DISBURSEMENT_COMPENSATED" notification
    And the disbursement of the loan of "em" reaches status "COMPENSATED" within 60 seconds
    And the loan of "em" is still APPROVED after the disbursement outcome

  Scenario: A rejected loan gets a rejection notification and no disbursement
    Given customer "hoa" owns a fresh Keycloak account
    And officer "khoa" owns a fresh Keycloak account
    When "hoa" submits a valid loan application
    And officer "khoa" rejects the loan of "hoa" with reason "POLICY" and an internal note
    Then the loan of "hoa" reaches status "REJECTED" within 60 seconds
    And the loan of "hoa" ends with exactly one "REJECTED" notification
    And the loan of "hoa" has no "DISBURSED" notification
    And no disbursement exists for the loan of "hoa"

  Scenario: Marking a notification as read lowers the unread count and only for its owner
    Given customer "lan" owns a fresh Keycloak account
    And customer "minh" owns a fresh Keycloak account
    And officer "nam" owns a fresh Keycloak account
    When "lan" submits a valid loan application
    And officer "nam" approves the loan of "lan"
    And the loan of "lan" ends with exactly one "DISBURSED" notification
    And the unread notification count of "lan" reaches 2
    And "lan" notes the unread notification count
    And "lan" marks the "DISBURSED" notification of the loan of "lan" as read
    Then the unread notification count of "lan" is one lower than noted
    And "minh" cannot mark a notification of "lan" as read

  @ui
  Scenario: The notification screen shows the simulated notifications and mark-as-read updates the badge
    Given customer "oanh" owns a fresh Keycloak account
    And officer "phuc" owns a fresh Keycloak account
    When "oanh" submits a valid loan application
    And officer "phuc" approves the loan of "oanh"
    And the loan of "oanh" ends with exactly one "DISBURSED" notification
    And "oanh" signs in to the SPA through the Keycloak login page
    And the customer opens the notifications page in the SPA
    Then the SPA lists 2 notifications, all flagged as simulated, with 2 unread
    When the customer marks the "Đã giải ngân" notification as read in the SPA
    Then the SPA shows 1 unread notification and the navigation badge shows "1"
    And the unread notification count of "oanh" reaches 1
