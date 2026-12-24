@NT-5 @NT-6 @BR-04 @BR-05 @BR-06 @BR-07
Feature: US2 - Officers decide the loans waiting in the approval queue

  Scenario Outline: The queue shows score and band for every band (<band>)
    Given customer "an" owns a fresh Keycloak account
    And officer "binh" owns a fresh Keycloak account
    When "an" submits a loan application of <amount> VND over <term> months with monthly income <income> VND
    Then officer "binh" sees the loan of "an" in the approval queue with band "<band>" and a consistent score

    Examples:
      | band          | amount    | term | income   |
      | ELIGIBLE      | 100000000 | 24   | 20000000 |
      | MANUAL_REVIEW | 300000000 | 24   | 20000000 |
      | NOT_ELIGIBLE  | 500000000 | 48   | 5000000  |

  Scenario: An officer approves a loan and the decision is final
    Given customer "chi" owns a fresh Keycloak account
    And officer "dung" owns a fresh Keycloak account
    When "chi" submits a valid loan application
    And officer "dung" approves the loan of "chi"
    Then the last call of "dung" answers 200
    And the loan of "chi" reaches status "APPROVED" within 60 seconds
    And the decision recorded for the loan of "chi" is "APPROVED" by officer "dung"
    And the loan of "chi" is no longer in the approval queue of officer "dung"

  Scenario: A rejection needs a reason code from the fixed catalogue and keeps the note internal
    Given customer "em" owns a fresh Keycloak account
    And officer "giang" owns a fresh Keycloak account
    When "em" submits a valid loan application
    And officer "giang" rejects the loan of "em" without a reason
    Then the last call of "giang" answers 400
    And the last call of "giang" reports invalid field "reasonCode"
    When officer "giang" rejects the loan of "em" with reason "HIGH_DEBT_RATIO" and an internal note
    Then the last call of "giang" answers 200
    And the loan of "em" reaches status "REJECTED" within 60 seconds
    And the decision recorded for the loan of "em" keeps reason code "HIGH_DEBT_RATIO"
    And the customer view of the loan of "em" shows neither the internal note nor a score

  Scenario: A rejected loan cannot be approved afterwards and gets no disbursement
    Given customer "hoa" owns a fresh Keycloak account
    And officer "khoa" owns a fresh Keycloak account
    And officer "lan" owns a fresh Keycloak account
    When "hoa" submits a valid loan application
    And officer "khoa" rejects the loan of "hoa" with reason "POLICY" and an internal note
    And officer "lan" approves the loan of "hoa"
    Then the last call of "lan" answers 409
    And the last call of "lan" fails with code "ALREADY_DECIDED"
    And the loan of "hoa" reaches status "REJECTED" within 60 seconds
    And the decision recorded for the loan of "hoa" is "REJECTED" by officer "khoa"

  Scenario: An approval cannot be overturned by a later rejection
    Given customer "minh" owns a fresh Keycloak account
    And officer "nam" owns a fresh Keycloak account
    And officer "oanh" owns a fresh Keycloak account
    When "minh" submits a valid loan application
    And officer "nam" approves the loan of "minh"
    And officer "oanh" rejects the loan of "minh" with reason "OTHER" and an internal note
    Then the last call of "oanh" answers 409
    And the last call of "oanh" fails with code "ALREADY_DECIDED"
    And the decision recorded for the loan of "minh" is "APPROVED" by officer "nam"

  Scenario: An admin cannot decide a loan
    Given customer "phuc" owns a fresh Keycloak account
    And the seeded admin account is known as "quan"
    When "phuc" submits a valid loan application
    And the loan of "phuc" reaches status "WAITING_APPROVAL" within 60 seconds
    And "quan" tries to approve the loan of "phuc"
    Then the last call of "quan" answers 403
    And no decision is recorded for the loan of "phuc"
    And the loan of "phuc" reaches status "WAITING_APPROVAL" within 60 seconds

  Scenario: An account holding both OFFICER and ADMIN created straight in Keycloak is still refused
    Given customer "rang" owns a fresh Keycloak account
    And officer "son" owns a fresh Keycloak account
    And "son" additionally holds the realm role ADMIN assigned directly in Keycloak
    When "rang" submits a valid loan application
    And the loan of "rang" reaches status "WAITING_APPROVAL" within 60 seconds
    And officer "son" approves the loan of "rang"
    Then the last call of "son" answers 403
    And the last call of "son" fails with code "ROLE_CONFLICT"
    And no decision is recorded for the loan of "rang"

  Scenario: An officer cannot decide a loan that is their own
    Given officer "tam" owns a fresh Keycloak account
    And "tam" additionally holds the realm role CUSTOMER assigned directly in Keycloak
    When "tam" submits a valid loan application
    And the loan of "tam" reaches status "WAITING_APPROVAL" within 60 seconds
    And officer "tam" approves the loan of "tam"
    Then the last call of "tam" answers 403
    And the last call of "tam" fails with code "SELF_DECISION"
    And no decision is recorded for the loan of "tam"

  @ui
  Scenario: An officer approves a loan from the queue screen
    Given customer "uyen" owns a fresh Keycloak account
    And officer "vinh" owns a fresh Keycloak account
    When "uyen" submits a valid loan application
    And "vinh" signs in to the SPA through the Keycloak login page
    And officer "vinh" opens the approval queue page in the SPA
    Then the SPA queue row of the loan of "uyen" shows the score that officer "vinh" reads from the API and the label "Đủ điều kiện"
    When the officer approves the loan of "uyen" from the SPA queue
    Then the SPA confirms the decision with "Đã duyệt hồ sơ." and the row disappears for the loan of "uyen"
    And the loan of "uyen" reaches status "APPROVED" within 60 seconds
    And the decision recorded for the loan of "uyen" is "APPROVED" by officer "vinh"

  @ui
  Scenario: The SPA refuses a rejection without a reason and then rejects with one
    Given customer "xuan" owns a fresh Keycloak account
    And officer "yen" owns a fresh Keycloak account
    When "xuan" submits a valid loan application
    And "yen" signs in to the SPA through the Keycloak login page
    And officer "yen" opens the approval queue page in the SPA
    And the officer tries to reject the loan of "xuan" from the SPA queue without choosing a reason
    Then the SPA dialog asks for a rejection reason and stays open
    When the officer chooses reason "Thu nhập không đủ" and confirms the rejection in the SPA dialog
    Then the SPA confirms the decision with "Đã từ chối hồ sơ." and the row disappears for the loan of "xuan"
    And the loan of "xuan" reaches status "REJECTED" within 60 seconds
    And the decision recorded for the loan of "xuan" keeps reason code "INSUFFICIENT_INCOME"
