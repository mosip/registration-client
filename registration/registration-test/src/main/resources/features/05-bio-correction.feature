@regression @bioCorrection
Feature: Biometric correction
  Biometric correction from login through packet upload.
  Credentials, preferred language and UIN come from config.properties.
  Identity / documents / biometrics come from the testdata template.

  @BioCorrection
  Scenario: Biometric correction
    Given the registration client is ready
    And the scenario is labeled "BioCorrection"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "BioCorrection"
    And registration control data from config
    And UIN from config
    When the biometric correction request is prepared from the feature data
    And the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts biometric correction
    And the operator selects registration languages
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated
