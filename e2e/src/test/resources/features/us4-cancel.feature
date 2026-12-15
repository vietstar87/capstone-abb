@NT-9 @BR-12 @BR-13
Feature: US4 - A customer cancels a loan that has not reached the approval queue

  Scenario: A loan cancelled before the queue is closed and never reaches an officer
    Given customer "an" owns a fresh Keycloak account
    And officer "binh" owns a fresh Keycloak account
    When "an" submits a valid loan application and cancels it straight away
    Then the last call of "an" answers 200
    And the cancelled loan of "an" is reported as CANCELLED with a closing time
    And the loan of "an" never appears in the queue of officer "binh" while the pipeline settles
    And officer "binh" cannot decide the cancelled loan of "an": 409 LOAN_NOT_DECIDABLE
    And no disbursement exists for the loan of "an"
    And the loan of "an" stays "CANCELLED"

  Scenario: Cancelling twice is refused explicitly
    Given customer "chi" owns a fresh Keycloak account
    When "chi" submits a valid loan application and cancels it straight away
    And "chi" cancels the loan of "chi"
    Then the last call of "chi" answers 409
    And the last call of "chi" fails with code "LOAN_NOT_CANCELLABLE"

  Scenario: Once the loan waits for approval it can no longer be cancelled
    Given customer "dung" owns a fresh Keycloak account
    When "dung" submits a valid loan application
    And the loan of "dung" reaches status "WAITING_APPROVAL" within 60 seconds
    And "dung" cancels the loan of "dung"
    Then the last call of "dung" answers 409
    And the last call of "dung" fails with code "LOAN_NOT_CANCELLABLE"
    And the loan of "dung" stays "WAITING_APPROVAL"

  Scenario: After a cancellation the customer may submit a new loan
    Given customer "em" owns a fresh Keycloak account
    When "em" submits a valid loan application and cancels it straight away
    And "em" submits a valid loan application
    Then the last call of "em" answers 201
    And "em" has exactly 2 loans in the list

  Scenario: A customer cannot cancel someone else's loan
    Given customer "giang" owns a fresh Keycloak account
    And customer "hoa" owns a fresh Keycloak account
    When "giang" submits a valid loan application
    And "hoa" cancels the loan of "giang"
    Then the last call of "hoa" answers 404
    And the loan of "giang" reaches status "WAITING_APPROVAL" within 60 seconds

  @ui
  Scenario: The SPA offers no cancel or edit action once the loan is waiting for approval
    Given customer "khoa" owns a fresh Keycloak account
    When "khoa" submits a valid loan application
    And the loan of "khoa" reaches status "WAITING_APPROVAL" within 60 seconds
    And "khoa" signs in to the SPA through the Keycloak login page
    And the customer opens the detail of the loan of "khoa" in the SPA
    Then the SPA detail of the loan of "khoa" shows the status "Chờ duyệt"
    And the SPA detail offers neither a cancel nor an edit action
