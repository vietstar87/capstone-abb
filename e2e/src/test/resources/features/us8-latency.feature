@NFR-07 @NFR-08
Feature: Latency of the asynchronous flow stays under one minute

  Scenario: A submitted loan reaches WAITING_APPROVAL within one minute and a decision is visible within one minute
    Given a latency-test customer and officer exist
    When the customer submits a valid loan and the time until WAITING_APPROVAL is measured
    Then the loan reached WAITING_APPROVAL within 60 seconds
    When the officer approves it and the time until the customer sees the result is measured
    Then the decision result was visible to the customer within 60 seconds
