@regression @new
Feature: New registration
  End-to-end New registration from operator login through packet upload.
  Credentials and preferred language come from config.properties.
  Identity / documents / biometrics come from testdata templates.

  @smoke @NewAdult
  Scenario: New Adult registration
    Given the registration client is ready
    And the scenario is labeled "NewAdult"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "NewAdult"
    And registration control data from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a new registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @NewAdultExceptionLeftEye
  Scenario: New Adult with left eye biometric exception
    Given the registration client is ready
    And the scenario is labeled "NewAdultExceptionLeftEye"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "NewAdultExceptionLeftEye"
    And registration control data from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a new registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @NewAdultExceptionLefthand
  Scenario: New Adult with left hand biometric exception
    Given the registration client is ready
    And the scenario is labeled "NewAdultExceptionLefthand"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "NewAdultExceptionLefthand"
    And registration control data from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a new registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @NewChildMinor
  Scenario: New Child Minor registration
    Given the registration client is ready
    And the scenario is labeled "NewChildMinor"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "NewChildMinor"
    And registration control data from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a new registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @NewChildMinorExceptionLeftHand
  Scenario: New Child Minor with left hand biometric exception
    Given the registration client is ready
    And the scenario is labeled "NewChildMinorExceptionLeftHand"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "NewChildMinorExceptionLeftHand"
    And registration control data from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a new registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @NewChildInfant
  Scenario: New Child Infant registration
    Given the registration client is ready
    And the scenario is labeled "NewChildInfant"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "NewChildInfant"
    And registration control data from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a new registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @NewChildInfantExceptionEyeParent
  Scenario: New Child Infant with parent eye biometric exception
    Given the registration client is ready
    And the scenario is labeled "NewChildInfantExceptionEyeParent"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "NewChildInfantExceptionEyeParent"
    And registration control data from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a new registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated
