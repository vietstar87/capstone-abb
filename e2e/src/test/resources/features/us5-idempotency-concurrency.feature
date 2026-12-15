@NT-10 @NT-11 @BR-03 @BR-04 @BR-10 @BR-11
Feature: US5 - Idempotency, concurrency and redelivery

  Scenario: A client retry with the same key and body returns the original loan
    Given customer "an" owns a fresh Keycloak account
    When "an" submits a valid loan application
    And "an" sends the same valid loan application again with the same Idempotency-Key
    Then the last call of "an" answers 200
    And the retry of "an" returns the very loan id created first
    And "an" has exactly 1 loan in the list

  Scenario: The same key with a different body is a conflict
    Given customer "binh" owns a fresh Keycloak account
    When "binh" submits a valid loan application
    And "binh" sends a different loan application with the Idempotency-Key already used
    Then the last call of "binh" answers 409
    And the last call of "binh" fails with code "IDEMPOTENCY_KEY_REUSED"
    And "binh" has exactly 1 loan in the list

  Scenario: The retry still returns the original after the loan has moved on
    Given customer "chi" owns a fresh Keycloak account
    When "chi" submits a valid loan application
    And the loan of "chi" reaches status "WAITING_APPROVAL" within 60 seconds
    And "chi" sends the same valid loan application again with the same Idempotency-Key
    Then the last call of "chi" answers 200
    And the retry of "chi" returns the very loan id created first
    And "chi" has exactly 1 loan in the list

  Scenario: Parallel submissions with different keys create exactly one loan
    Given customer "dung" owns a fresh Keycloak account
    When "dung" fires 5 loan submissions at the same instant, each with its own Idempotency-Key
    Then exactly one of the parallel submissions was created and every other one was refused with 409 ACTIVE_LOAN_EXISTS
    And "dung" has exactly 1 loan in the list

  Scenario: Parallel submissions sharing one key all answer with the same loan
    Given customer "em" owns a fresh Keycloak account
    When "em" fires 5 identical loan submissions at the same instant with one shared Idempotency-Key
    Then every parallel submission answered with the same loan id
    And "em" has exactly 1 loan in the list

  Scenario: Two officers deciding at the same instant produce a single decision
    Given customer "giang" owns a fresh Keycloak account
    And officer "hoa" owns a fresh Keycloak account
    And officer "khoa" owns a fresh Keycloak account
    When "giang" submits a valid loan application
    And the loan of "giang" reaches status "WAITING_APPROVAL" within 60 seconds
    And officers "hoa" and "khoa" decide the loan of "giang" at the same instant, one approving and one rejecting
    Then exactly one of officers "hoa" and "khoa" succeeded and the other got 409 ALREADY_DECIDED
    And the final status of the loan of "giang" matches the single recorded decision

  Scenario: Two identical approvals at the same instant are not applied twice
    Given customer "lan" owns a fresh Keycloak account
    And officer "minh" owns a fresh Keycloak account
    And officer "nam" owns a fresh Keycloak account
    When "lan" submits a valid loan application
    And the loan of "lan" reaches status "WAITING_APPROVAL" within 60 seconds
    And officers "minh" and "nam" both approve the loan of "lan" at the same instant
    Then exactly one of officers "minh" and "nam" succeeded and the other got 409 ALREADY_DECIDED
    And the loan of "lan" reaches status "APPROVED" within 60 seconds

  Scenario: A redelivered LoanSubmitted event is processed only once
    Given customer "oanh" owns a fresh Keycloak account
    And officer "redeliver-officer" owns a fresh Keycloak account
    When "oanh" submits a valid loan application
    And the loan of "oanh" reaches status "WAITING_APPROVAL" within 60 seconds
    And the assessment of the loan of "oanh" is noted
    And the original record of the loan of "oanh" on topic "loan-applications" is read back and resent twice
    Then the assessment of the loan of "oanh" is unchanged and the loan is in the queue exactly once

  Scenario: Redelivered decision and scoring events do not repeat disbursement or notifications
    Given customer "phuc" owns a fresh Keycloak account
    And officer "quan" owns a fresh Keycloak account
    When "phuc" submits a valid loan application
    And officer "quan" approves the loan of "phuc"
    And the loan of "phuc" reaches status "APPROVED" within 60 seconds
    And the disbursement of the loan of "phuc" reaches status "SUCCEEDED" within 60 seconds
    And the loan of "phuc" ends with exactly one "DISBURSED" notification
    And the disbursement and notifications of the loan of "phuc" are noted
    And the original record of the loan of "phuc" on topic "approval-decisions" is read back and resent twice
    And the original record of the loan of "phuc" on topic "scoring-results" is read back and resent twice
    Then after the redelivery the loan of "phuc" still has one decision, one disbursement and one notification per outcome
