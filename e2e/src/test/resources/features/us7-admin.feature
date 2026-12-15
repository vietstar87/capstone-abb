@NT-13 @NT-16 @BR-06 @BR-07
Feature: Admin manages accounts, roles and failed events but never decides loans

  Scenario: Admin creates an account and grants a role; both appear in the permission-log
    Given the seeded Admin is signed in to the Admin Service API
    When the Admin creates an account with role CUSTOMER through the Admin Service
    Then the new account can sign in with its password
    And the permission-log lists the creation of that account
    When the Admin grants the role OFFICER to that account
    Then the grant is accepted
    And the permission-log lists the GRANT of OFFICER to that account as OK

  Scenario: A forbidden role combination is refused with ROLE_CONFLICT and logged
    Given the seeded Admin is signed in to the Admin Service API
    When the Admin creates an account with role OFFICER through the Admin Service
    And the Admin grants the role ADMIN to that account
    Then the grant is refused with 409 ROLE_CONFLICT
    And the permission-log lists the GRANT of ADMIN to that account as REJECTED

  Scenario: The Admin cannot decide a loan
    Given the seeded Admin is signed in to the Admin Service API
    And a customer has a loan waiting for approval for the Admin check
    When the Admin tries to approve that loan
    Then the decision is refused with 403
    And the loan is still WAITING_APPROVAL

  Scenario: An officer that was also made ADMIN directly in Keycloak still cannot decide
    Given a customer has a loan waiting for approval for the Admin check
    And an officer account that was also given the ADMIN role directly in Keycloak
    When that account tries to approve the waiting loan
    Then the decision is refused with 403 ROLE_CONFLICT
    And the loan is still WAITING_APPROVAL

  Scenario: A permanently failed loan shows as a failed event and its replay is refused and logged
    Given the seeded Admin is signed in to the Admin Service API
    And a loan failed permanently through the forced scoring failure
    Then the Admin failed-events list shows an event of that loan
    When the Admin replays that failed event
    Then the replay is refused with 409 REPLAY_NOT_ALLOWED
    And the loan is still FAILED
    And the replay-log lists that refused replay attempt

  @ui
  Scenario: The Admin sees the failed loan and its failed event in the browser
    Given a loan failed permanently through the forced scoring failure
    When the seeded Admin opens the Admin loans page in the browser
    Then the Admin loans page lists that loan as failed
    And the Admin failed-events page lists that loan
