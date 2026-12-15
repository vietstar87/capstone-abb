@NT-2 @NT-3 @NT-4 @BR-01 @BR-02 @BR-08 @BR-09 @FR-005
Feature: US1 - A customer submits a loan application (REST API on the real stack)

  Scenario: A valid application is accepted and moves on to the approval queue by itself
    Given customer "an" owns a fresh Keycloak account
    When "an" submits a valid loan application
    Then the last call of "an" answers 201
    And the new loan of "an" is PENDING with a time-sortable UUID id
    And the loan of "an" reaches status "WAITING_APPROVAL" within 60 seconds

  Scenario: Loan ids are unique, not guessable counters and sort by creation time
    Given customer "binh" owns a fresh Keycloak account
    And customer "chi" owns a fresh Keycloak account
    When "binh" submits a valid loan application
    And "chi" submits a valid loan application
    Then the loan ids of "binh" and "chi" are distinct UUIDs and the later one sorts after the earlier one

  Scenario: The smallest values allowed by the contract are accepted
    Given customer "dung" owns a fresh Keycloak account
    When "dung" submits a loan application of 10000000 VND over 6 months with monthly income 5000000 VND
    Then the last call of "dung" answers 201

  Scenario Outline: A field outside its limit is refused and the response names the field (<field>)
    Given customer "em" owns a fresh Keycloak account
    When "em" submits a loan application with amount <amount>, term <term>, purpose "<purpose>", income <income> and currency "<currency>"
    Then the last call of "em" answers 400
    And the last call of "em" reports invalid field "<field>"
    And "em" has no loans

    Examples:
      | field                 | amount     | term | purpose                 | income    | currency |
      | amount                | 9999999    | 24   | Mua xe oto cho gia dinh | 20000000  | VND      |
      | amount                | 2000000001 | 24   | Mua xe oto cho gia dinh | 20000000  | VND      |
      | termMonths            | 100000000  | 5    | Mua xe oto cho gia dinh | 20000000  | VND      |
      | termMonths            | 100000000  | 61   | Mua xe oto cho gia dinh | 20000000  | VND      |
      | purpose               | 100000000  | 24   | ngan                    | 20000000  | VND      |
      | declaredMonthlyIncome | 100000000  | 24   | Mua xe oto cho gia dinh | 4999999   | VND      |
      | declaredMonthlyIncome | 100000000  | 24   | Mua xe oto cho gia dinh | 500000001 | VND      |
      | currency              | 100000000  | 24   | Mua xe oto cho gia dinh | 20000000  | USD      |

  Scenario: A submission without an Idempotency-Key is refused
    Given customer "giang" owns a fresh Keycloak account
    When "giang" submits a valid loan application without an Idempotency-Key header
    Then the last call of "giang" answers 400
    And the last call of "giang" reports invalid field "Idempotency-Key"
    And "giang" has no loans

  Scenario: A customer with a loan in progress cannot open a second one
    Given customer "hoa" owns a fresh Keycloak account
    When "hoa" submits a valid loan application
    And "hoa" submits a valid loan application
    Then the last call of "hoa" answers 409
    And the last call of "hoa" fails with code "ACTIVE_LOAN_EXISTS"
    And "hoa" has exactly 1 loan in the list

  Scenario: A customer cannot see another customer's loan, notifications or disbursement
    Given customer "khoa" owns a fresh Keycloak account
    And customer "lan" owns a fresh Keycloak account
    When "khoa" submits a valid loan application
    Then "lan" cannot read the loan of "khoa" and gets 404 NOT_FOUND
    And the loan list of "lan" does not contain the loan of "khoa"
    And "lan" cannot read the disbursement of the loan of "khoa"
    And the notifications of "lan" do not mention the loan of "khoa"

  Scenario: The customer never sees the credit score that the officer sees
    Given customer "minh" owns a fresh Keycloak account
    And officer "nam" owns a fresh Keycloak account
    When "minh" submits a valid loan application
    And the loan of "minh" reaches status "WAITING_APPROVAL" within 60 seconds
    Then the approval queue shows a score and a band for the loan of "minh" to officer "nam"
    And the loan detail, the loan list and the notifications of "minh" never expose a credit score

  Scenario: A customer disabled in Keycloak cannot submit and nothing is created or published
    Given customer "oanh" was disabled in Keycloak after logging in
    When "oanh" submits a valid loan application
    Then the last call of "oanh" answers 403
    And the last call of "oanh" fails with code "CUSTOMER_INACTIVE"
    And "oanh" has no loans
    And no LoanSubmitted event mentioning the customer "oanh" is on topic loan-applications
