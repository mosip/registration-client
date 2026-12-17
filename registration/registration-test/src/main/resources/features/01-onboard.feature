@regression @onboard
Feature: Operator and reviewer onboarding
  Login and biometric data come from config.properties and testdata templates.
  Run after initial launch (-Dmodule.run=initiallaunch).

  @smoke @OperatorOnboard
  Scenario: Operator onboard
    Given the registration client is ready
    And the scenario is labeled "2operatoronboard"
    And operator login data from config
    And identity data starts from template "2operatoronboard"
    And registration control data from config
    When the operator completes onboard using the feature login and biometric data
    Then the registration RID should be generated

  @ReviewerOnboard
  Scenario: Reviewer onboard
    Given the registration client is ready
    And the scenario is labeled "3revieweronboard"
    And reviewer login data from config
    And identity data starts from template "3revieweronboard"
    And registration control data from config
    When the reviewer completes onboard using the feature login and biometric data
    Then the registration RID should be generated
