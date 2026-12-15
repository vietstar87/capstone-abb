@serial @NT-12 @NT-13 @NT-14 @BR-14 @BR-11 @NFR-01 @NFR-04 @NFR-05
Feature: Failures and restarts lose no loan

  Scenario Outline: Stopping <service> in the middle of the flow loses nothing
    Given a resilience-test customer and officer exist
    When a loan travels the whole approve flow while "<service>" is stopped at its hop and started again
    Then the loan ends APPROVED with a SUCCEEDED disbursement and exactly one APPROVED and one DISBURSED notification

    Examples:
      | service              |
      | loan-service         |
      | scoring-service      |
      | approval-service     |
      | disbursement-service |
      | notification-service |

  Scenario: A forced permanent scoring failure ends FAILED once, notifies once and lands on the DLT
    Given a resilience-test customer and officer exist
    When the customer submits a loan whose amount ends in 999
    Then the loan becomes FAILED and stays FAILED
    And exactly one LOAN_FAILED notification exists for that loan
    And a test Kafka consumer finds the loan's record on loan-applications.DLT
    When scoring-service and notification-service are restarted
    Then the loan is still FAILED with exactly one LOAN_FAILED notification

  Scenario: down then up without removing volumes keeps all data
    Given a resilience-test customer and officer exist
    And the customer has a loan that the officer approved and whose disbursement succeeded
    When the whole stack is taken down without removing volumes and brought up again
    Then the pre-created customer can still sign in
    And the loan, its assessment, its decision, its disbursement and its notifications are all still there
