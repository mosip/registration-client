@regression @update
Feature: Update UIN registration
  End-to-end Update UIN from operator login through packet upload.
  Credentials, preferred language and UIN come from config.properties.
  Identity / update attributes come from testdata templates.

  @smoke @UpdateAdultDemo
  Scenario: Update Adult demographics
    Given the registration client is ready
    And the scenario is labeled "UpdateAdultDemo"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateAdultDemo"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateAdultBio
  Scenario: Update Adult biometrics
    Given the registration client is ready
    And the scenario is labeled "UpdateAdultBio"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateAdultBio"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateAdultDocuments
  Scenario: Update Adult documents
    Given the registration client is ready
    And the scenario is labeled "UpdateAdultDocuments"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateAdultDocuments"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateAdultDemoBioDoc
  Scenario: Update Adult demographics biometrics and documents
    Given the registration client is ready
    And the scenario is labeled "UpdateAdultDemoBioDoc"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateAdultDemoBioDoc"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateAdultBioExceptionEye
  Scenario: Update Adult biometrics with eye exception
    Given the registration client is ready
    And the scenario is labeled "UpdateAdultBioExceptionEye"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "UpdateAdultBioExceptionEye"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateAdultBioExceptionLeftHand
  Scenario: Update Adult biometrics with left hand exception
    Given the registration client is ready
    And the scenario is labeled "UpdateAdultBioExceptionLeftHand"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "UpdateAdultBioExceptionLeftHand"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildMinorDemo
  Scenario: Update Child Minor demographics
    Given the registration client is ready
    And the scenario is labeled "UpdateChildMinorDemo"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateChildMinorDemo"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildMinorBio
  Scenario: Update Child Minor biometrics
    Given the registration client is ready
    And the scenario is labeled "UpdateChildMinorBio"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateChildMinorBio"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildMinorBioExcep
  Scenario: Update Child Minor biometrics with exception
    Given the registration client is ready
    And the scenario is labeled "UpdateChildMinorBioExcep"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "UpdateChildMinorBioExcep"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildMinorDemoBioExcep
  Scenario: Update Child Minor demographics and biometrics with exception
    Given the registration client is ready
    And the scenario is labeled "UpdateChildMinorDemoBioExcep"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "UpdateChildMinorDemoBioExcep"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildMinorDemoGuard
  Scenario: Update Child Minor demographics with guardian
    Given the registration client is ready
    And the scenario is labeled "UpdateChildMinorDemoGuard"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateChildMinorDemoGuard"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildInfantDemo
  Scenario: Update Child Infant demographics
    Given the registration client is ready
    And the scenario is labeled "UpdateChildInfantDemo"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateChildInfantDemo"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildInfantBio
  Scenario: Update Child Infant biometrics
    Given the registration client is ready
    And the scenario is labeled "UpdateChildInfantBio"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateChildInfantBio"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildInfantDemoGuard
  Scenario: Update Child Infant demographics with guardian
    Given the registration client is ready
    And the scenario is labeled "UpdateChildInfantDemoGuard"
    And operator login data from config
    And supervisor login data from config
    And identity data starts from template "UpdateChildInfantDemoGuard"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated

  @UpdateChildInfantDemoGuardExcep
  Scenario: Update Child Infant demographics with guardian and exception
    Given the registration client is ready
    And the scenario is labeled "UpdateChildInfantDemoGuardExcep"
    And operator login data from config
    And supervisor login data from config
    And reviewer login data from config
    And identity data starts from template "UpdateChildInfantDemoGuardExcep"
    And registration control data from config
    And UIN from config
    When the operator opens the login screen
    And the operator selects the application language
    And the operator logs in with the operator login data
    And the operator synchronizes master data
    And the operator starts an update UIN registration using UIN from config
    And the operator fills demographics documents and biometrics from the feature data
    And the operator accepts the registration preview
    And the operator authenticates the packet with operator login data
    And the reviewer authenticates the packet with reviewer login data
    And the operator views the acknowledgement
    And the supervisor approves the packet with supervisor login data
    And the operator uploads the packet
    And the operator logs out
    Then the registration RID should be generated
