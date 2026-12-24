@NT-1 @NT-15 @NFR-02 @NFR-06 @NFR-03
Feature: Operations - healthy start and one trace id across services

  Scenario: The system started by one command is fully healthy
    Then every compose service is running and healthy and every init job exited 0

  Scenario: The trace id of POST /loans is found in the logs of every service on the approve branch
    Given a trace-test customer and officer exist
    When the customer submits a valid loan and the response X-Trace-Id is kept
    And the officer approves the loan once it waits for approval
    And the disbursement and the notification of the approved loan are recorded
    Then the logs of "loan-service" mention that trace id
    And the logs of "scoring-service" mention that trace id
    And the logs of "approval-service" mention that trace id
    And the logs of "disbursement-service" mention that trace id
    And the logs of "notification-service" mention that trace id

  Scenario: The trace id of POST /loans is found in Loan, Scoring and Approval logs on the reject branch
    Given a trace-test customer and officer exist
    When the customer submits a valid loan and the response X-Trace-Id is kept
    And the officer rejects the loan once it waits for approval
    Then the logs of "loan-service" mention that trace id
    And the logs of "scoring-service" mention that trace id
    And the logs of "approval-service" mention that trace id
