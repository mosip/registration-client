# AGENTS.md

This file provides guidance to AI agent when working with code in this repository.

## Build Commands

All commands must be run from inside the `registration/` directory (the Maven parent project).

```bash
# Full build (skip tests and GPG signing)
cd registration && mvn clean install -Dgpg.skip -DskipTests

# Build with tests
cd registration && mvn clean install -Dgpg.skip

# Build a single module
cd registration && mvn clean install -Dgpg.skip -DskipTests -pl registration-services

# Run tests in a specific module
cd registration && mvn test -pl registration-services

# Run a single test class
cd registration && mvn test -pl registration-services -Dtest=PacketHandlerServiceTest

# Sonar analysis
cd registration && mvn verify sonar:sonar -Psonar -Dgpg.skip -DskipTests
```

**Requirements:** JDK 21.0.3, Maven 3.9.6, Go 1.21+ (only for `native/`)

### Native tools (`native/`, Go)

`migration.exe` and `rollback.exe` are built from `native/`, outside Maven. Run these from `native/`:

```bash
go vet ./...
go test ./...
GOOS=windows GOARCH=amd64 go build -ldflags "-H=windowsgui" -o dist/migration.exe ./cmd/migration
GOOS=windows GOARCH=amd64 go build -ldflags "-H=windowsgui" -o dist/rollback.exe  ./cmd/rollback
```

On Windows, `./build.ps1` runs vet, test and both builds (`-TestOnly` skips the builds). Use `GOARCH=amd64` for `go vet`/`go test` too; some tests overflow on 386. See `native/README.md`.

### CI

`.github/workflows/push-trigger.yml` builds with Maven (Java 21), then runs `go vet` / `go test` and cross-compiles the two exes into `registration-launcher/target`, then builds and pushes the Docker image. The Nexus publish and Sonar jobs need organisation secrets and fail harmlessly on forks.

## Module Architecture

The project is a Maven multi-module build under `registration/`:

| Module | Role |
|---|---|
| `registration-api` | SPI interfaces for pluggable hardware (document scanner, geo-position) |
| `registration-api-stub-impl` | No-op stub implementations of those SPIs for development/testing |
| `registration-launcher` | `_launcher.jar`, the only entry point (`Initialization`). Verifies manifests and orchestrates upgrades. Compiled with `--release 11` and must not depend on any other module (see Upgrades below) |
| `registration-services` | All business logic, data access, sync, packet handling — no UI dependencies |
| `registration-client` | JavaFX desktop UI; depends on `registration-services` |
| `registration-test` | End-to-end automation tests using a real running client |
| `ref-impl/` | Reference hardware implementations (commented out of parent pom by default) |

Outside Maven: `native/` holds the Go sources for `migration.exe` / `rollback.exe` (Java 11 → 21 JRE swap and its rollback), and `registration/configure.sh` packages the release (signs jars and manifests, builds `lib.zip`, `jre21.zip`, `reg-client.zip` and `run.bat`).

## Key Architectural Patterns

### Spring Context Bootstrap

`ClientApplication` (JavaFX `Application` subclass) bootstraps Spring via `AnnotationConfigApplicationContext(AppConfig.class)` during JavaFX `init()`. Spring beans are not available before this point. `SessionContext.setApplicationContext()` stores the context for static access throughout the app.

### Configuration Loading Order

`DaoConfig` runs first — it initializes the embedded Apache Derby database (encrypted with a machine-specific key via TPM or software fallback), then loads all `GlobalParam` rows from Derby into `ApplicationContext.applicationMap`. Properties in `mosip-application.properties` provide defaults; the DB values override at runtime after sync.

### Offline-First with Sync Jobs

The client operates fully offline using local Derby. Quartz-scheduled jobs (defined in `jobs/impl/`) periodically sync with the MOSIP server when online:
- `MasterSyncJob` — pulls master data (locations, document types, etc.)
- `PublicKeySyncJob` / `KeyPolicySyncJob` — key material sync
- `RegistrationPacketSyncJob` / `RegistrationPacketUploadJob` — packet status and upload
- `UserDetailServiceJob` — operator details
- `SynchConfigDataJob` — global parameters

### Registration Packet Flow

1. UI controllers in `registration-client` collect demographic/biometric data into DTOs
2. `PacketHandlerServiceImpl` assembles everything using `commons-packet` library's `PacketWriter`
3. Packet is encrypted client-side via `ClientCryptoFacade` (TPM-backed if available)
4. `PacketSynchServiceImpl` syncs packet status; `PacketUploadServiceImpl` uploads to server

### JavaFX UI Structure

- `ClientPreLoader` shows a splash screen while `ClientApplication.init()` runs the heavy Spring boot + initial sync. Before that it runs `ClientSetupValidator`, which checks every `lib/` file against `lib/MANIFEST.MF` and re-downloads failures to `.TEMP/`
- `Initialization` in `registration-launcher` is the true `main()` entry point (the launcher jar's `Main-Class`). `registration-client.jar` has no `main()`; the launcher starts `ClientApplication` only on a normal startup
- FXML files under `registration-client/src/main/resources/fxml/` are paired with `@Component` controller classes
- `BaseController` provides common navigation helpers; all screen controllers extend it
- `GenericController` drives the dynamic registration form, rendering fields from `IdentitySchema` (downloaded from server and stored in Derby)

### Biometric Device Integration (MDM)

`MosipDeviceSpecificationFactory` discovers SBI-compliant biometric devices by scanning localhost ports at startup. Device interaction goes through `BioServiceImpl` → MDM spec DTOs in `mdm/`. The SPI in `registration-api` allows injecting alternative scanner/geo-position implementations.

### AOP Security

`AuthenticationAdvice` and `ResponseSignatureAdvice` in `util/advice/` intercept service calls annotated with `@PreAuthorizeUserId` to enforce that the logged-in operator has the required role before executing sensitive operations.

### Local Database

Apache Derby embedded DB. Schema lives in `registration-services/src/main/resources/sql/<version>/` with versioned migration scripts. `DaoConfig` calls `SoftwareUpdateHandler.upgradeLocalDatabase()` at startup, which runs the pending scripts (`updateDerbyDB()`) by comparing the installed version against the applied ones.

### Upgrades (1.3.0+)

Full design: `design/registration/registration-upgrade.md`, which maps each acceptance criterion of issue #807 to the code. Keep it in step with any change to the upgrade flow or its operator messages.

- **Two phases.** In the running app, `SoftwareUpdateHandler` only downloads the root `./MANIFEST.MF` entries into `.artifacts/` (resumable, in the background) and records the new `./MANIFEST.MF`. It never writes to `lib/` or touches `run.bat`. `HeaderController` then prompts *Restart Now / Restart Later*. On the next start, `_launcher.jar` decides what to do.
- **Dual manifests.** Root `./MANIFEST.MF` (+ `.sig`) drives versioning and lists only the migration artifacts (`jre21.zip`, `_launcher.jar`, `migration.exe`, `rollback.exe`, `run.bat`). `lib/MANIFEST.MF` (+ `.sig`, shipped inside `lib.zip`) holds the per-file hashes of `lib/`. Signatures are verified with the `provider.pem` embedded in the launcher. Both manifests carry a `Java-Version` main attribute (the bundled JRE's `JAVA_VERSION`, written by `ManifestCreator --java-version` in `configure.sh` before signing); pre-1.3.0 manifests lack it, meaning Java 11.
- **Launcher paths** (`StartupEvaluator` → `Initialization`): versions match → normal startup (`RootFileRestorer` checks `run.bat`, then `MigrationCleaner`, then `ClientApplication`); versions differ on Java 11 → `JreMigrationStager` stages the JRE migration and starts `migration.exe`; versions differ on Java 21+ → `LibUpdater` stages the new lib in `.TEMP/`. `run.bat` copies `.TEMP/*` into `lib/` on the next start.
- **Integrity recovery (Cases A–D).** A failing file under a valid signature is re-downloaded, re-verified and staged, and the operator is asked to restart. An invalid signature shows a security alert and exits without downloading anything. A missing `.sig` is downloaded once.
- **Java 11 → 21 migration.** `migration.exe` swaps `jre/` (backing up `jre11/` and `run.bat_jre11`) and runs `rollback.exe` if it fails before the swap completes. If the JRE in the app root cannot be identified (neither 11 nor 21+), `StartupEvaluator` returns `ABORT_UNSUPPORTED_JRE`, and `Initialization.handleUnknownJre` shows "Critical error detected. Attempting recovery..." and picks one of two recovery paths on whether `.startup-verified` exists. Without it, the launcher verifies `rollback.exe` against the root manifest and starts it with `--wait-pid` (`RollbackLauncher`). `rollback.exe` restores the JRE, `run.bat`, and the previous `lib/`, `db/` and `./MANIFEST.MF` from the old updater's `BackUp/` folder, and once the previous version is back deletes both exes. With `.startup-verified` present (rollback would refuse, since the client may have recorded data), the launcher instead verifies (or downloads) `jre21.zip` and `migration.exe` and starts `migration.exe --repair-jre` (`JreRepairLauncher`), which replaces only `jre/` from the verified zip and never rolls back. Both exes otherwise refuse and change nothing once `.startup-verified` exists (the upgraded client has started), and treat any JRE older than 21 (never "not 21") as the old one; `rollback.exe` restores the previous application only onto a `jre/` that is exactly Java 11. Rollback is possible only until the first normal start on Java 21, when `MigrationCleaner` removes `migration.exe`, `rollback.exe`, `run.bat_jre11` and `.artifacts/`. It removes the `jre11/` backup on a later start, once the client has written `.startup-verified` (after its login screen loads) for the installed version.
- **Constraints:**
  - The launcher's Java 11 path must use only JDK and launcher classes, never anything from `registration-client` or `registration-services` (which are Java 21 bytecode).
  - Launcher dialogs go through `LauncherDialogs`, which skips them in a headless JVM.
  - Never stage root files in `.TEMP/`, because `run.bat` copies everything there into `lib/`. Use `.TEMP.restore/` instead.
  - The previous version's behaviour (1.2.0.x) comes from jars already installed on machines and cannot be changed by this repo.
- **Operator messages.** In-app texts are in `registration-client/src/main/resources/messages_{en,fr,ar}.properties`; non-ASCII must be written as `\uXXXX` escapes (`messages_fr.properties` is cp1252). Launcher, splash-screen and native dialogs are English-only string literals.

## Configuration

- Application properties: `registration-services/src/main/resources/props/mosip-application.properties` (defaults only; runtime values come from DB after sync)
- External runtime config is pulled from `mosip-config` repo on the MOSIP server (URL configured via `mosip.hostname`)
- `mosip.hostname` and related server URLs must be set in the DB / properties before the client can sync

## End-to-End Automation Tests (`registration-test`)

These are UI-level TestFX tests that drive a running Registration Client instance via **Cucumber** feature files under `registration-test/src/main/resources/features/`. They are not standard unit tests — they require a live client and a configured environment.

Identity field payloads live in `registration-test/src/main/resources/testdata/*.json` and are selected by scenario steps. Configure `registration-test/src/main/resources/config.properties` with operator credentials and environment details (`scenariosToRun` / `cucumber.filter.tags` optional), then run via the packaged JAR / `run.bat` per the module `README.md`.

## Sonar Coverage Exclusions

DTOs, entities, repositories, FXML controllers, enums, and UI utility classes are excluded from coverage analysis (see `sonar.coverage.exclusions` in the parent `pom.xml`). Focus unit test efforts on `service/`, `jobs/`, `validator/`, `util/` and `update/` packages, and on `registration-launcher`.

## Test Side Effects

Some `registration-services` tests (for example `ManifestCreatorTest`) rewrite `registration-services/MANIFEST.MF` and create `registration-services/lib/`. Restore them before committing:

```bash
git restore registration/registration-services/MANIFEST.MF && rm -rf registration/registration-services/lib
```
