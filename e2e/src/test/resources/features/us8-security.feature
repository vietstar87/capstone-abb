@NT-16 @NT-17 @BR-06 @BR-07 @BR-08
Feature: Security boundaries between users, services and data

  Scenario: A user token is rejected on /internal/** even when the user is granted the SERVICE role
    Given a freshly created security-test customer
    And the Keycloak admin API grants the realm role SERVICE to that customer
    When that customer calls the internal customer eligibility endpoint with the user token
    Then the internal call is rejected as unauthenticated or forbidden

  Scenario: A service token for the wrong audience is rejected on /internal/**
    When a service token issued for a different audience calls the internal customer eligibility endpoint
    Then the internal call is rejected as unauthenticated or forbidden
    And the correctly scoped loan-service token is accepted on the same endpoint

  Scenario: A customer cannot read another customer's loan
    Given a freshly created security-test customer
    And another security-test customer owns an active loan
    When the first customer reads that loan by id
    Then the response is 404 NOT_FOUND and reveals nothing of the loan
    And the owner can still read that loan

  @ui
  Scenario: No token is kept in browser storage after sign-in and reload
    Given a freshly created security-test customer
    When the customer signs in through Keycloak in the browser and reloads the page
    Then the browser localStorage and sessionStorage hold no access, refresh or id token

  Scenario: The loan service database role cannot read the customer schema
    When psql connects as loan_app and reads a table of the customer_svc schema
    Then PostgreSQL answers permission denied for schema customer_svc
