@regression @lost
Feature: Lost UIN registration
  End-to-end Lost UIN from operator login through packet upload.
  Credentials, preferred language and UIN come from config.properties.
  Identity / documents / biometrics come from testdata templates.

  @smoke @LostAdult
  Scenario: Lost Adult registration
    Given the registration client is ready
    And the scenario is labeled "LostAdult"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "LostAdult"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a lost UIN registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @LostAdultExceptionLeftEye
  Scenario: Lost Adult with left eye biometric exception
    Given the registration client is ready
    And the scenario is labeled "LostAdultExceptionLeftEye"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "LostAdultExceptionLeftEye"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a lost UIN registration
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

  @LostAdultExceptionRighthand
  Scenario: Lost Adult with right hand biometric exception
    Given the registration client is ready
    And the scenario is labeled "LostAdultExceptionRighthand"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "LostAdultExceptionRighthand"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a lost UIN registration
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

  @LostChildMinor
  Scenario: Lost Child Minor registration
    Given the registration client is ready
    And the scenario is labeled "LostChildMinor"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "LostChildMinor"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a lost UIN registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @LostChildMinorExceptionRightHand
  Scenario: Lost Child Minor with right hand biometric exception
    Given the registration client is ready
    And the scenario is labeled "LostChildMinorExceptionRightHand"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "LostChildMinorExceptionRightHand"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a lost UIN registration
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

  @LostChildInfant
  Scenario: Lost Child Infant registration
    Given the registration client is ready
    And the scenario is labeled "LostChildInfant"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "LostChildInfant"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts a lost UIN registration
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated
