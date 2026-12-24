@NT-2 @NT-3 @ui
Feature: US1 - Submitting a loan application in the SPA (real Keycloak login, Playwright)

  Scenario: A customer signs in and submits a loan with the mouse
    Given customer "an" owns a fresh Keycloak account
    When "an" signs in to the SPA through the Keycloak login page
    And the customer opens the new loan form from the navigation and submits 100000000 VND over 24 months with monthly income 20000000 VND
    Then the SPA shows the detail of a new loan whose status becomes "Chờ duyệt"
    And the loan shown by the SPA is the only loan of "an" in the API and is not scored for the customer

  Scenario: A customer submits a loan using only the keyboard
    Given customer "binh" owns a fresh Keycloak account
    When "binh" signs in to the SPA through the Keycloak login page
    And the customer reaches the new loan form and submits 100000000 VND over 24 months with monthly income 20000000 VND using only the keyboard
    Then the SPA shows the detail of a new loan whose status becomes "Chờ duyệt"
    And the loan shown by the SPA is the only loan of "binh" in the API and is not scored for the customer

  Scenario: The form controls carry accessible labels, hints and error state
    Given customer "chi" owns a fresh Keycloak account
    When "chi" signs in to the SPA through the Keycloak login page
    And the customer opens the new loan form from the navigation
    Then each loan field is reachable by its visible label and described by its hint
    And the invalid amount field exposes aria-invalid and an alert region names the problem after a failed submit

  Scenario: An empty form is refused in the browser and every field is flagged
    Given customer "dung" owns a fresh Keycloak account
    When "dung" signs in to the SPA through the Keycloak login page
    And the customer submits an empty loan form from the navigation
    Then every loan field is flagged invalid with a visible message

  Scenario: An amount above the limit is refused before anything is sent
    Given customer "em" owns a fresh Keycloak account
    When "em" signs in to the SPA through the Keycloak login page
    And the customer submits 3000000000 VND over 24 months with monthly income 20000000 VND from the new loan form
    Then the amount field shows an error and no loan exists for "em"
