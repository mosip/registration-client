# MOSIP Registration Client: Revamp of full & patch upgrades including Java 11 to Java 21 Migration approach

> **Scope and tickets.** This document covers two deliveries:
> - The **upgrade revamp** — download-and-record handler, `_launcher.jar` as the only entry point, dual manifests, signature and integrity recovery (Cases A–D), resumable downloads, and step 6 cleanup — is [#807](https://github.com/mosip/registration-client/issues/807). The section [#807 Acceptance Criteria](#807-acceptance-criteria) maps each criterion to the part of this document and the code that meets it.
> - The **Java 11 → Java 21 JRE migration** (`migration.exe` / `rollback.exe`, steps 3–4a) was delivered separately and is a non-goal of #807. It is described here because the launcher orchestrates it.

## Problem Statement

The MOSIP Registration Client is currently running on Java Runtime Environment (JRE) 11 and must migrate to JRE 21 while operating under significant constraints:

1. **Immutable Launcher:** The existing `run.bat` file cannot be modified by the application and is hardcoded to use `jre\bin\javaw` with `-cp lib/*`.

2. **Limited Deployment Capability:** The client can only download and place files in the `lib/` (during full upgrade) or `.TEMP/` (during partial/patch upgrade) directories. It cannot modify files outside these directories, including batch files or the JRE folder itself.

3. **Operational Environment:** The application must continue functioning during the migration process, and operators need a clear upgrade path without manual intervention for JRE swapping.

4. **Integrity & Security:** The migration must maintain file integrity checks and ensure secure verification of new artifacts before execution.

5. **Zero-Downtime Requirement:** The migration should be transparent to the operator with minimal disruption. Failed migrations must be rollback-able immediately or at any point thereafter.

**Core Challenge:** How can an application running on Java 11 orchestrate a complete JRE swap to Java 21 when it cannot modify `run.bat` and is confined to lib/.TEMP directories?

### How the update works in our previous versions (<1.3.0)

1. Client detects version change - Polls maven_metadata.xml on the upgrade server and compares version numbers
2. Backup existing state - Backs up bin/, lib/, db/ and ./MANIFEST.MF into the configured backup folder
3. Download new files - Fetches server manifest, replaces local manifest, downloads all new/changed files into lib/ (On full upgrade) or .TEMP/ (on patch upgrades)
4. On failure → During full upgrade, automatic rollback. Existing logic restores from backup automatically if any step fails
5. Prompt operator to restart - run.bat picks up new JARs from lib/ on next launch

**The Constraint — Why Normal Update Cannot Do This Migration**
Switching from JRE 11 to JRE 21 requires changing run.bat to point to a new JRE folder. But the update mechanism can only write files to lib/ and.TEMP/ — it cannot touch run.bat, run.exe, or anything in the app root directly. The migration requires a different approach.

### Rolling back the 1.2.0.x → 1.3.0 (Java 21) upgrade

`rollback.exe` is in the installation folder from the moment the launcher prepares the migration until the
first normal startup of 1.3.0, when step 6 removes it before the login screen loads. The `jre11/` backup it restores from is removed on a later start, once the 1.3.0 client has reached its login screen. It is run automatically when `migration.exe` fails before the JRE swap completes; after the swap, `migration.exe` does not roll back and asks the operator to restart instead.
An operator can also run it by hand, for example after *"JRE migration complete"* and before starting
the application.

What rollback restores:

| Item | Restored from |
|------|---------------|
| `jre/` (Java 11) | `jre11/` |
| `run.bat` | `run.bat_jre11`. If that backup is missing, the restored JRE is not Java 21, and `run.bat` is absent or the Java 21 script, the standard pre-1.3.0 `run.bat` is written; otherwise `run.bat` is left unchanged |
| `lib/` (the 1.2.0.x jars) | `BackUp/<version>_<date>/lib`, the backup taken by "Update now" |
| `db/` (the 1.2.0.x database) | `BackUp/<version>_<date>/db`, taken together with `lib/`, so the database matches the restored application. Left as it is if the backup has no `db/` |
| `./MANIFEST.MF` | `BackUp/<version>_<date>/MANIFEST.MF` |

It also removes `.artifacts/`, the contents of `.TEMP/`, `jre21_temp/`, `.UNKNOWN_JARS` and the 1.3.0
`MANIFEST.MF.sig`. About a second after the dialog is closed, `migration.exe` and `rollback.exe` are deleted too,
so the installation folder matches 1.2.0.x again apart from the log files (`launcher.log`, `migration.log`,
`rollback.log`), which are kept for support.

**Rollback is available only until the upgraded client has started.** Once the 1.3.0 client has reached its
login screen it writes `.startup-verified`, and from then on `rollback.exe` (and `migration.exe`) refuse to run
and change nothing: the client may have recorded registrations and synced data that a rollback would lose, and
the 1.3.0 database changes would not match the 1.2.0.x application. The dialog is *"Rollback is not available:
version N of the Registration Client has already started successfully on this computer, and rolling back now
could lose the data recorded since the upgrade. Nothing was changed. If the application cannot start, contact
support or reinstall the Registration Client."* The launcher deletes `.startup-verified` whenever it stages a
Java 11 → 21 migration, so a marker from an earlier install never blocks a rollback that is needed.

After the dialog *"Rollback complete. The previous version has been restored. Start the application using
run.bat. The update will be offered again from the next start, or right away through Check Updates on the home
screen after login."*:

1. Start the client with `run.bat`. The 1.2.0.x application opens on Java 11. Nothing is downloaded and no
   migration runs.
2. The *"Update Now / Update Later"* prompt is not shown on this first start: 1.2.0.x recorded "no update
   available" when *Update now* was clicked, and reads that value before it checks the server again. It is
   shown from the next start, or straight away through the *Check Updates* tile on the home screen after login.
   *Update Later* continues with 1.2.0.x as normal. *Update Now* repeats the upgrade from the beginning.

**Do not delete the `BackUp/` folder** (or the folder set in `mosip.reg.rollback.path`) while an upgrade is in
progress. Rollback needs it to bring back the 1.2.0.x jars. If it is missing, rollback still restores Java 11
and `run.bat`, but the dialog says the previous version could not be restored, and the next `run.bat` start
retries the upgrade. The progress of every run is written to `rollback.log` in the installation folder.

---

## Proposed Solution

### Changes to Existing `softwareUpdateHandler`

The existing `softwareUpdateHandler` detects a version mismatch by comparing the local `./MANIFEST.MF` version against the server's `maven-metadata.xml`. From 1.3.0 onwards, its behaviour changes as follows:

| Step | Existing behaviour (<1.3.0) | New behaviour (1.3.0+) |
|------|-----------------------------|------------------------|
| Version check | Compare local `./MANIFEST.MF` vs `maven-metadata.xml` | Compare local `./MANIFEST.MF` vs `maven-metadata.xml` |
| Manifest download | Download server manifest → replace `./MANIFEST.MF` | Download server manifest → replace `./MANIFEST.MF` and lib.zip brings in `lib/MANIFEST.MF` |
| Artifact download | Download each manifest entry → `lib/` (blocking, foreground) | Download each entry in `./MANIFEST.MF` → `.artifacts/` (resumable, background, with progress). The application stays usable during the download. `lib.zip` and `lib/MANIFEST.MF` are **not** downloaded here; `_launcher.jar` fetches them on restart |
| Prompt | Prompt operator to restart after all downloads complete | After all downloads complete: *"The update has been downloaded. Click Restart Now…"* with *Restart Now / Restart Later* (see [Operator Messages](#operator-messages)). Never restarts on its own, except a forced update (only *Restart Now*) |
| On restart | `run.bat` picks up new JARs from `lib/` or from `.TEMP/` | `_launcher.jar` takes over — detects version diff, determines JRE path, orchestrates migration or lib update |

**Key invariant:** `softwareUpdateHandler` only downloads artifacts and updates `./MANIFEST.MF`. It never unzips, never copies to `lib/`, and never touches `run.bat`. All decisions about what to do with downloaded artifacts are delegated to `_launcher.jar` on the next restart.

---

### Architecture Overview

The solution employs a **two-phase launcher strategy** with manifest-driven orchestration:

#### Phase 1: Download & Prepare (softwareUpdateHandler, running on Java 11)
- `softwareUpdateHandler` detects version mismatch between `./MANIFEST.MF` and `maven-metadata.xml` on the upgrade server.
- Downloads new `./MANIFEST.MF` from server → replaces existing `./MANIFEST.MF`.
- In version `< 1.3.0` → Downloads each entry in the new `./MANIFEST.MF` → `lib/`
- In version >= 1.3.0 -> Downloads each entry in the new `./MANIFEST.MF` → `.artifacts/` (resumable, background)
  - `jre21.zip` (Compressed Java 21 JRE)
  - `migration.exe` (JRE swap logic, runs as a separate process)
  - `rollback.exe` (recovery logic, runs as a separate process)
  - `run.bat` (Java 21 compatible launcher script)
  - `_launcher.jar` (compiled Java 21, target 11 — contains new `Initialization` entry point)
- Once all downloads complete, prompts operator to restart the application: *"The update has been downloaded. Click Restart Now to restart the application and install it. If you are in the middle of a registration, click Restart Later; the update will be installed the next time you start the application."* with *Restart Now / Restart Later*. On a forced update (the update freeze time has passed) the prompt says the update *"must be installed now"* and offers only *Restart Now*.
- If a download fails: *"The update could not be downloaded. Please try again, or use Check Updates on the home screen later."* The partial files stay in `.artifacts/` so the retry resumes.
- Note: `lib.zip` is **not** in `./MANIFEST.MF` — it is downloaded on-demand by `_launcher.jar` after restart when a version diff is detected.

#### Phase 2: JRE Swap & Launch (Coordinated Transition)
1. `run.bat` launches application, JVM loads `_launcher.jar` first (guaranteed by alphabetical sorting: `_launcher.jar` = ASCII 95 < 'a' = ASCII 97). This ordering guarantee is critical only for the one-time `<1.3.0 → 1.3.0` transition, where the old `registration-client.jar` still contains an `Initialization` class. From 1.3.0 onwards, `registration-client.jar` has no `main()` entry point, so `_launcher.jar` is unambiguously the sole entry point regardless of classpath order.

2. `Initialization` class in `_launcher.jar` is the entry point. On every startup:
   - **Verify external `./MANIFEST.MF` signature:**
     - If `./MANIFEST.MF` is missing → *"The update manifest is missing (MANIFEST.MF). Please repair or reinstall the Registration Client."*, exit JVM.
     - If `./MANIFEST.MF.sig` is missing → download it from the upgrade server once, then verify (Case C). If it still cannot be obtained → *"Unable to obtain MANIFEST.MF signature. Startup aborted."*
     - If signature is invalid → *"Security alert: MANIFEST.MF signature invalid. Startup aborted."*, exit JVM (Case B).
     - If the signed manifest has no version → *"The update manifest appears corrupt (MANIFEST.MF). Please repair or reinstall the Registration Client."*, exit JVM.
   - **Compare version in `./MANIFEST.MF` vs `lib/MANIFEST.MF`:**
     - If versions match → verify the `lib/MANIFEST.MF` signature the same way (missing `.sig` → downloaded once, Case C; invalid → *"Security alert: lib/MANIFEST.MF signature invalid. Startup aborted."*, Case B), then proceed to normal startup (step 6).
     - If `lib/MANIFEST.MF` is present but unreadable → *"The client installation appears corrupt (lib/MANIFEST.MF). Please repair or reinstall the Registration Client."*, exit JVM.
     - If versions differ → determine migration path based on current JRE version (detected via `System.getProperty("java.version")`; since `run.bat` hardcodes `jre\bin\javaw`, this always reflects the JRE in the app root): Java 11 → step 3, Java 21 or later → step 5. Any other version, or a `java.version` that cannot be read, means the JRE in the app root cannot be identified → *"Critical error detected. Attempting recovery..."*: before the upgraded client has started (no `.startup-verified`) `_launcher.jar` starts `rollback.exe`; after it has started, it starts `migration.exe --repair-jre` (see Scenario 3 and [JRE repair](#jre-repair-after-the-upgraded-client-has-started)).

3. **If versions differ and JRE is 11 (JRE migration path):**
   - Ensure migration artifacts are in `.artifacts/`:
     - **`<1.3.0 → 1.3.0` transition only:** `softwareUpdateHandler` (old behaviour) downloaded artifacts into `lib/`. Copy `_launcher.jar`, `jre21.zip`, `migration.exe`, `rollback.exe`, `run.bat` from `lib/` → `.artifacts/`. This protects them from subsequent `lib/` cleanup.
     - **1.3.0+ onwards:** artifacts already downloaded directly to `.artifacts/` by `softwareUpdateHandler`. No copy needed.
   - Verify each artifact in `.artifacts/` against its hash in the signature-verified `./MANIFEST.MF`. A missing or tampered artifact is restored from the upgrade server (Case D), and the run stops with *"Integrity restored. Please exit & restart the application manually."*
   - Stage the new lib exactly as in step 5: download and verify `lib/MANIFEST.MF` + `.sig`, resumable-download `lib.zip`, unzip it and verify every file. `.TEMP/` is only written once everything has verified (contains new JARs, `logback.xml`, updated `lib/MANIFEST.MF`).
   - If `jre21_temp/` does not exist → unzip `.artifacts/jre21.zip` → `jre21_temp.partial/`, renamed to `jre21_temp/` only when complete. A leftover `jre21_temp.partial/` is deleted first.
   - Copy the verified `migration.exe` and `rollback.exe` from `.artifacts/` to the app root (always overwritten).
   - If `run.bat_jre11` backup does not exist → backup current `run.bat` → `run.bat_jre11`.
   - Start `migration.exe` and exit JVM.
   - While this runs the operator sees a progress window: *"Preparing the update. Please wait…"*, followed by *"Checking the update files…"*, *"Downloading the update (x of y MB)…"*, *"Unpacking the update…"*, *"Verifying the update files…"*, *"Unpacking Java 21…"* and *"Switching to Java 21. The application will close and restart…"*.
   - On failure: *"Security alert: lib/MANIFEST.MF signature invalid. Update aborted."* (Case B), *"Insufficient disk space while preparing the update. Please free up space and restart."*, or *"Failed to prepare the update: &lt;reason&gt;"*. The JVM exits and nothing has been changed in `jre/` or `lib/`.

4. **`migration.exe` (running as a separate process — idempotent, resumable):**
   - Waits for the launcher JVM to exit (up to 60 seconds) so `jre/` is no longer locked.
   - **Guards, checked before anything is changed:**
     - If `.startup-verified` exists, the migrated client has already started, so there is nothing to migrate. Running again would only empty `lib/`. → *"The Registration Client has already been migrated to Java 21, and version N has started successfully on this computer. Nothing was changed. Start the application using run.bat."* (exit 0, no rollback).
     - If a file it copies from `.artifacts/` is missing (`_launcher.jar`, `run.bat`, and `jre21.zip` when the JRE still has to be extracted) → fail without changing anything. On Java 21 or later the dialog is *"Migration could not start: … Nothing was changed. Start the application using run.bat."*; on an older JRE the failure is handled as below (rollback). Before this check, a run with no `.artifacts/` emptied `lib/` and could not put `_launcher.jar` back, leaving a client that could not start.
   - Every "old JRE" decision means *older than Java 21* (an unreadable version counts as old), so a later JRE (Java 22+) from a future update is never backed up as `jre11/` or rolled back.
   - If JRE is older than Java 21 and `jre11/` backup does not exist → backup `jre/` → `jre11/`.
   - If `jre21_temp/` exists → delete `jre/`, rename `jre21_temp/` → `jre/`.
   - If `jre21_temp/` does not exist → unzip `.artifacts/jre21.zip` → `jre21_temp/`, then delete `jre/`, rename `jre21_temp/` → `jre/`.
   - Delete all files under `lib/`.
   - Copy `_launcher.jar` from `.artifacts/` → `lib/`.
   - Copy `run.bat` from `.artifacts/` → application root.
   - Show dialog: *"JRE migration complete. Please start the application using run.bat."* Exit on OK.
   - On failure before the JRE swap is complete → start `rollback.exe` (step 4a), which shows its own dialog. If `rollback.exe` cannot be started: *"Migration failed: &lt;reason&gt; Rollback could not be started: &lt;reason&gt;"*.
   - On failure after the JRE swap is complete (`jre/` is already Java 21) → no rollback: *"Migration could not be completed: &lt;reason&gt; The JRE is already in place and nothing was rolled back. Please restart the application to finish the migration."* The next start re-runs the remaining steps.
   - Writes `migration.log` in the app root.
   - On next operator-initiated start, `run.bat` copies `.TEMP/*` → `lib/` (existing run.bat behaviour), then launches the JVM. `_launcher.jar` detects JRE 21, versions now match, proceeds to normal startup.

4a. **`rollback.exe` (idempotent — safe to run multiple times):**

   **When it is invoked:**
   | Trigger | Invoked By | Condition |
   |---------|-----------|-----------|
   | `migration.exe` fails mid-execution | `migration.exe` itself | `jre11/` backup exists AND `jre/` is missing or partially populated |
   | `jre21_temp/` unzip incomplete | `migration.exe` | `jre21_temp/` exists but JRE rename cannot complete |
   | Disk space exhaustion during `migration.exe` | `migration.exe` | Any file operation throws an out-of-space exception |
   | Operator manually runs `rollback.exe` | Operator | Any time post-migration failure; remains available until step 6 cleanup |

   **Started by `_launcher.jar` when the JRE cannot be identified and the upgraded client has not started yet** (no `.startup-verified`; inconsistent JRE on startup, or an unrecognisable JRE after a force-kill; Scenario 3, N7): the JRE is neither 11 nor 21 or later, or its `java.version` cannot be read. Once `.startup-verified` exists, rollback is refused, so the launcher repairs the JRE instead ([JRE repair](#jre-repair-after-the-upgraded-client-has-started)). After the root manifest signature has been verified, the launcher shows *"Critical error detected. Attempting recovery..."*, then (`RollbackLauncher`):
   - Checks `rollback.exe` against its hash in the signature-verified `./MANIFEST.MF`. The app-root copy is used if it matches; otherwise the verified copy in `.artifacts/`; otherwise it is downloaded from the upgrade server to `.TEMP.restore/`, verified and copied to the app root. A binary that cannot be verified is never started.
   - Starts it detached with `--wait-pid <launcher pid>` and exits. `rollback.exe` waits (up to 60 seconds) for the launcher JVM to exit, so `jre/` and `lib/_launcher.jar` are no longer locked, then runs as above and shows its own result dialog.
   - If no verified `rollback.exe` can be obtained or started (for example, offline with no local copy): *"Critical error detected, and the automatic recovery could not be started: &lt;reason&gt;. Connect the client to the network and start the application again to retry the recovery. If the problem persists, reinstall the Registration Client."* The JVM exits.

   **What it does:**
   - **Guard:** if `.startup-verified` exists (the upgraded client has already started), change nothing and show the *"Rollback is not available…"* dialog (see [Rolling back the 1.2.0.x → 1.3.0 upgrade](#rolling-back-the-120x--130-java-21-upgrade)).
   - If `jre11/` exists and is a Java 11 runtime (its `release` file reads Java 11) → delete `jre/` (if present), rename `jre11/` → `jre/`. A `jre11/` that is not Java 11 (damaged, emptied, or another version) is not moved: that would delete `jre/`, possibly a working Java 21, for a runtime that cannot start either version. Both folders are left as they are for support, and the rest of rollback continues as if there were no `jre11/`.
   - If a leftover `jre21_temp.partial/` exists → delete it. If `jre21_temp/` exists → delete it, unless `jre/` is unusable (see below), when it is kept for repairing `jre/`.
   - If `jre/` is Java 11 and `run.bat_jre11` exists → delete current `run.bat`, rename `run.bat_jre11` → `run.bat`. On any other `jre/` the 1.3.0 `lib/` stays, so its Java 21 `run.bat` and `run.bat_jre11` are both left as they are.
     If `run.bat_jre11` is missing, `jre/` is Java 11 and the current `run.bat` is the Java 21 one (or absent) → write the pre-1.3.0 (Java 11) `run.bat`.
   - **If `jre/` is Java 11 → restore the previous application from the backup the old (<1.3.0) `softwareUpdateHandler` took before downloading** (`<mosip.reg.rollback.path>/<previous version>_<date>/`, default `BackUp/`):
     - Replace `lib/` with the backup's `lib/`. This removes `_launcher.jar` and every 1.3.0 file. The copy is staged in `lib.rollback/` and swapped in only once complete.
     - Replace `db/` with the backup's `db/`, staged in `db.rollback/` the same way. The backup's `db/` was taken together with its `lib/`, so the database matches the restored application. If the backup has no `db/`, `db/` is left as it is. Because of the guard above, the upgraded client has not started, so nothing it recorded is lost; only data written by 1.2.0.x between the *Update now* backup and the restart would be, and that window has no registration activity.
     - Restore `./MANIFEST.MF` from the backup, and delete the 1.3.0 `./MANIFEST.MF.sig`.
     - Delete `.UNKNOWN_JARS`. It lists the previous version's jars, and the pre-1.3.0 `run.bat` applies it on every start without deleting it.
     - The backup used is the newest one with a readable `MANIFEST.MF` version and a `lib/` that has jars and no `_launcher.jar`.
   - Delete `.TEMP/` contents; remove `.TEMP.restore/`, and `.artifacts/` unless `jre/` is unusable (it holds the verified `jre21.zip` needed to repair `jre/`).
   - Show dialog: *"Rollback complete. The previous version has been restored. Start the application using run.bat. The update will be offered again from the next start, or right away through Check Updates on the home screen after login."* Exit on OK.
     When nothing was restored (still on Java 21, no usable `jre11/`), the dialog is *"Rollback could not restore the previous version: the Java 21 runtime is still in place and no usable Java 11 backup (jre11) was found. The upgraded version remains installed. Start the application using run.bat."*
     If no usable backup is found, the JRE and `run.bat` are still restored, and the dialog is *"Rollback complete: the previous Java runtime has been restored, but the backup of the previous application version was not found, so it could not be restored. Starting run.bat will retry the upgrade."*
     If the rollback itself fails: *"Rollback failed: &lt;reason&gt; You can retry by running rollback.exe again."*
   - Writes `rollback.log` in the app root.
   - When the previous application was restored, remove `migration.exe` and `rollback.exe` from the app root after the operator closes the dialog, so the app root matches the previous version again. Windows cannot delete a running executable, so `rollback.exe` starts a hidden `cmd.exe` that waits about a second and then deletes both. The logs (`rollback.log`, `migration.log`) and `BackUp/` are kept. *Update now* copies fresh executables in again. When the previous application was not restored (still on Java 21, or no backup), both executables stay.

   **Why `lib/` has to be restored:** by the time rollback can run, the previous version's jars are gone from `lib/`. The old updater lists them in `.UNKNOWN_JARS` and the old `run.bat` deletes them on the restart that hands over to `_launcher.jar`; then `migration.exe` empties `lib/` again. If only `jre/` and `run.bat` were restored, `run.bat` would start `_launcher.jar` (the only jar left). The launcher would see the 1.3.0 `./MANIFEST.MF` with no `lib/MANIFEST.MF` on Java 11 and run the whole migration again, and the operator would never get back to the previous version.

   **No automatic retry after rollback:** with the previous `lib/` and `./MANIFEST.MF` back, `run.bat` starts the previous application, not the launcher. Its `softwareUpdateHandler` compares the restored `./MANIFEST.MF` with `maven-metadata.xml` and offers the normal *"Update now / Update later"* prompt. The prompt appears from the second start after rollback, or straight away through *Check Updates* on the home screen after login: the previous version's *Update now* stored "no update available" in its database, and its login screen reads that value at startup, before its own background check has recorded the new update. The migration is retried only when the operator chooses *Update now*, which re-downloads the artifacts and takes a fresh backup.

   **What it does NOT do:**
   - Does not run once the upgraded client has started (`.startup-verified`), so it never puts the previous version on a database the new version has changed.
   - Does not touch `lib/`, `db/` or `./MANIFEST.MF` unless `jre/` is Java 11 once `jre11/` has been restored, because the previous application cannot run on anything else. When `jre/` is Java 21 or later the upgrade simply stays in place. When `jre/` is missing, unreadable or another version and there is no `jre11/`, the runtime is unusable: nothing from the backup is put over the 1.3.0 files (that would only replace them with an application that still cannot start), `run.bat` is not changed, `jre21_temp/` and `.artifacts/` are kept as recovery material, and the dialog is *"Rollback could not restore the previous version: the Java runtime in the jre folder is missing or damaged (&lt;Java N / version could not be read&gt;), and no usable Java 11 backup (jre11) was found. The application files and the database were not changed. Please reinstall the Registration Client, or contact support."*
   - Does not attempt to re-download anything.

5. **If versions differ and JRE is 21 or greater (For future upgrades):**
   - Download new `lib/MANIFEST.MF` → `.TEMP/MANIFEST.MF` and `lib/MANIFEST.MF.sig` → `.TEMP/MANIFEST.MF.sig`.
   - Verify `.TEMP/MANIFEST.MF` signature. If invalid → *"Security alert: lib/MANIFEST.MF signature invalid. Update aborted."*, exit JVM (Case B). `lib.zip` is not downloaded.
   - Start resumable download of `lib.zip` → `.TEMP/lib.zip`.
   - Unzip `.TEMP/lib.zip` → `.TEMP/` (contains new JARs, `logback.xml`, updated `lib/MANIFEST.MF`). Every unpacked file is checked against its hash in the verified manifest, and any file the manifest does not list is rejected.
   - Implementation note: the manifest and `lib.zip` are downloaded to `.TEMP.zipstage/` and unpacked to `.TEMP.extract/`, which is renamed to `.TEMP/` only after everything has verified, so `run.bat` never copies a half-staged update into `lib/`.
   - The progress window shows *"Preparing the update. Please wait…"*, *"Downloading the update (x of y MB)…"*, *"Unpacking the update…"* and *"Verifying the update files…"*.
   - Show dialog: *"Update ready. Please restart the application."* Exit JVM on OK.
   - On failure: *"Update integrity check failed. Please restart the application to retry."* (a file failed its hash), *"Insufficient disk space while preparing the update. Please free up space and restart."*, or *"Update failed: &lt;reason&gt;"*. An interrupted download resumes on the next start.
   - On next operator-initiated start, `run.bat` copies `.TEMP/*` → `lib/`, then launches the JVM. `_launcher.jar` detects JRE 21, versions now match, proceeds to normal startup.

6. **If versions match (normal startup):**
   - Clean up migration artefacts if present (indicates a completed prior migration):
     - Remove `jre21_temp/` and `jre21_temp.partial/` if they exist.
     - Remove `run.bat_jre11` if exists.
     - Remove `migration.exe` if exists.
     - Remove `rollback.exe` if exists.
     - Remove the `jre11/` backup once the migrated client has started successfully. The client writes `.startup-verified` (holding the installed version) after its login screen loads; the launcher removes `jre11/` on a later normal start, when it runs on Java 21 or later from the application's own `jre/` and the marker names the version in `./MANIFEST.MF`. Only `rollback.exe` reads `jre11/`, and it is removed above, so the backup would otherwise stay behind as about 190 MB of unused files. A first start that fails keeps the backup, and so does any other runtime. A marker from an earlier attempt does not count: the launcher deletes `.startup-verified` when it stages a Java 11 → 21 migration (step 3).
     - Remove `.TEMP.restore/` if exists.
     - Remove `.artifacts/` if exists, unless it holds a resumable download (`.part` files) less than 30 days old from an interrupted later upgrade.
     - Cleanup is best-effort: a file that cannot be deleted is logged and startup continues. The logs (`migration.log`, `rollback.log`) are kept.
   - Before the cleanup, check the application-root files against the signature-verified `./MANIFEST.MF` (Case A for root files, below). A file restored on the previous start is placed first.
   - Proceed to normal startup (`LauncherImpl.launchApplication`). `ClientPreLoader` handles per-file hash verification against `lib/MANIFEST.MF` (Case A for `lib/` files, see below).

#### JRE repair after the upgraded client has started

If the JRE in the app root cannot be identified (as above) but `.startup-verified` exists, the upgraded client has already run on Java 21, so `lib/` and `db/` belong to the new version and must not be rolled back. Only the runtime is replaced:

1. `_launcher.jar` shows *"Critical error detected. Attempting recovery..."* (`JreRepairLauncher`).
2. It makes sure `.artifacts/jre21.zip` matches its hash in the signature-verified `./MANIFEST.MF`, downloading it from the upgrade server (resumable, with a *"Downloading the Java runtime. Please wait…"* progress dialog) into `.TEMP.restore/` and moving it into `.artifacts/` only after it verifies. It makes sure `migration.exe` in the app root is verified the same way (step 6 removed both).
3. It starts `migration.exe --repair-jre --wait-pid <pid>` and exits. If either file cannot be obtained (for example offline), it shows *"Critical error detected, and the automatic recovery could not be started: &lt;reason&gt;. Connect the client to the network …"* (or a disk-space message) and exits.
4. `migration.exe --repair-jre` (`upgrade.RepairJre`) works offline and never rolls back. It reads the required Java major from `./MANIFEST.MF`'s `Java-Version` (default 21) and, if `jre/` already is that version, changes nothing. Otherwise it re-checks `.artifacts/jre21.zip` against the root manifest, extracts it into `jre21_temp.partial/`, checks that the extracted runtime is the required version, renames `jre/` → `jre.broken/` and the extracted folder → `jre/` (putting `jre.broken/` back if the second rename fails), and then deletes `jre.broken/`. The extracted tree keeps the zip's `jre/` folder, so `jre/jre/` exists until `run.bat` flattens it on the next start, exactly as after a migration. `lib/`, `db/`, `run.bat` and the marker are not touched.
5. Dialogs: *"The Java runtime has been repaired (Java 21). Start the application using run.bat."*; *"…already Java 21, so there is nothing to repair. Nothing was changed."*; or *"The Java runtime could not be repaired: &lt;reason&gt;"* followed by *"Nothing was changed"* (inputs missing or invalid) or *"Nothing was rolled back"* (failure during the swap), and a request to start the application online to retry, or reinstall.

If Java cannot start at all (`jre/` missing or unusable for `javaw`), `run.bat` cannot start the launcher, so no automatic recovery is possible: before the client has started the operator runs `rollback.exe`; after it has started, the operator runs `migration.exe --repair-jre` by hand (it needs a verified `.artifacts/jre21.zip`) or reinstalls.

`jre.DetectMajor` (used by both exes) reads `jre/release` and, when that is missing, `jre/jre/release`, so a completed swap that `run.bat` has not flattened yet is still recognised as Java 21 (otherwise `rollback.exe` would treat it as a broken JRE).

#### Post-Migration (Java 21 Context)
- `Initialization` class in `_launcher.jar` executes standard application startup. The `main()` entry point is removed from `registration-client.jar` in 1.3.0 and all subsequent versions — `_launcher.jar` is the sole entry point.
- **Java bytecode compatibility constraint:** The JRE 11 branch in `_launcher.jar` must never reference or load any class from `registration-client.jar` or other Java 21 JARs. All migration logic must rely only on JDK classes and `_launcher.jar`-internal classes. `LauncherImpl.launchApplication()` is only invoked in the normal startup path (step 6), where the JVM is Java 21 and can safely load Java 21 bytecode. Accidentally importing a Java 21 class into the migration code path will cause `UnsupportedClassVersionError` on Java 11.
- `./MANIFEST.MF` drives all upgrades from 1.3.0 onwards. It does **not** contain a `lib.zip` entry — `lib.zip` is always downloaded on-demand when a version difference is detected.
- `lib/MANIFEST.MF` drives `ClientPreLoader`'s per-file integrity checks and patch upgrade tracking.
- All server downloads go to `.TEMP/` (JRE 21 path) or `.artifacts/` (JRE 11 path). `_launcher.jar` is the sole decision point for file placement. Nothing is downloaded directly to `lib/` from 1.3.0 onwards.
- All downloads must use resumable file download. Operator is prompted to restart after downloads complete — no auto-restart.

### Dual MANIFEST.MF Strategy

| Aspect | MANIFEST.MF (lib/) | MANIFEST.MF (root/) |
|--------|-------|---------|
| **Purpose** | Per-file integrity tracking for lib/ | Version tracking & upgrade orchestration |
| **Update Trigger** | Delivered inside `lib.zip`, applied when `run.bat` copies `.TEMP/ → lib/` | Downloaded by `_launcher.jar` on each startup |
| **Used By** | `ClientPreLoader` (hash verification), `_launcher.jar` (version comparison) | `_launcher.jar` (signature check, version comparison, upgrade trigger) |
| **Does NOT contain** | `lib.zip` entry | Per-file hashes of JARs |
| **Initial Creation** | Inside `lib.zip`, first applied during 1.3.0 migration | First time during 1.3.0, written to root if migration succeeds |
| **Main attributes** | `Manifest-Version` (client version), `Java-Version` | `Manifest-Version` (client version), `Java-Version` |

**`Java-Version`** (from 1.3.0) names the Java runtime the build ships and needs, for example `Java-Version: 21.0.3`. `configure.sh` reads it from the bundled JRE (`JAVA_VERSION` in `jre/release`, never hard-coded; the build fails if it cannot be read) and passes it to `ManifestCreator --java-version`, which writes it into both manifests. Because it is written before signing, it is covered by both signatures, and because the updater backs up `MANIFEST.MF`, every backup from 1.3.0 on records the runtime it needs. Manifests of releases before 1.3.0 do not have it; for those the runtime is Java 11 by convention.

Current readers:
- `rollback.exe` skips a backup whose `MANIFEST.MF` declares a `Java-Version` other than 11, so only a backup of a Java 11 application is restored onto the Java 11 JRE. A backup without the attribute is a pre-1.3.0 backup and is used as before.
- `_launcher.jar` reads it from the signature-verified root manifest (`ManifestVerifier.getJavaVersion`) and logs it next to the running JRE. Startup decisions still key on the running JRE (11 → migrate, 21+ → update). The attribute is what a future JRE repair will use to decide which runtime to fetch.

### Signature Verification Flow (Applies for both MANIFEST.MF (lib/) and MANIFEST.MF (root/))

Server MANIFEST.MF download 
         ↓ 
Download MANIFEST.MF.sig from server
         ↓
Verify signature using public key in _launcher.jar (1.3.0)
         ↓
   [Signature Valid?] 
         ├─ YES → Proceed to checksum verification of entries
         └─ NO → Log security alert, abort, display operator alert

**Case A: lib/MANIFEST.MF.sig valid, but any of the file hash fails**
This means the MANIFEST.MF is trustworthy (server is not compromised) but the specific file(s) was tampered locally. Recovery is safe:

- Re-download `<filename>` from upgrade server → `.TEMP/<filename>`
- Verify hash of `.TEMP/<filename>` against `MANIFEST.MF`. A download that still fails is deleted and startup reports a failure; nothing unverified is staged.
- **For `lib/` files:** done at startup by `ClientPreLoader` (`ClientSetupValidator`). The splash screen lists `"<filename> integrity check failed. Restored from server."` for each file, then `"Integrity restored. Please exit & restart the application manually."` (or, when some files could not be restored, `"Some files could not be restored from the server. Please exit & restart the application to retry."`) with the status *"Starting Registration Client : Restart Required"*. On restart, `run.bat` copies `.TEMP/<filename>` → `lib/<filename>`. A file in `lib/` that `lib/MANIFEST.MF` does not list is removed (`.UNKNOWN_JARS`) and the splash screen says *"Unrecognized files were removed from lib. Please exit & restart the application manually."*
- **For root-level files:** done by `_launcher.jar` on a normal startup (step 6, `RootFileRestorer`). The only root-manifest entry that lives in the app root is `run.bat`; `logback.xml` is in `lib/` and covered by `lib/MANIFEST.MF` above.
  - The progress window shows `"run.bat integrity check failed. Restoring from server..."` (or `"run.bat is missing. Restoring from server..."`).
  - A verified copy already in `.artifacts/` (from a downloaded upgrade) is used; otherwise `run.bat` is downloaded from the upgrade server. Its hash is verified against `./MANIFEST.MF`.
  - A failing `run.bat` is staged in `.TEMP.restore/`, not `.TEMP/`, because `run.bat` copies `.TEMP/*` into `lib/`; it is not replaced at once because it may be the script that started this launch. A missing `run.bat` is placed in the app root straight away, so the operator has it to restart with.
  - Inform operator: `"Integrity restored. Please exit & restart the application manually."` Exit JVM on OK.
  - On restart, `_launcher.jar` copies `.TEMP.restore/run.bat` to the app root (only if it still matches the manifest) before anything else.
  - If it cannot be restored (for example, the client is offline), startup is aborted and the JVM exits. The operator sees *"run.bat is corrupt (integrity check failed) and could not be restored from the upgrade server: &lt;reason&gt;. Startup aborted. Connect the client to the network and start the application again; the file is restored from the server when the client is online."* (*"run.bat is missing …"* when the file is absent). A tampered `run.bat` is never run past this check, even offline.
  - If the root files cannot be checked at all (read error): *"The application files could not be checked against MANIFEST.MF: &lt;reason&gt;. Startup aborted."*

**Case B: MANIFEST.MF.sig itself is invalid**
This suggests server compromise or a MITM attack. Re-downloading anything is unsafe:

- Alert operator: *"Security alert: MANIFEST.MF signature invalid. Startup aborted."* For the lib manifest: *"Security alert: lib/MANIFEST.MF signature invalid. Startup aborted."* at startup, or *"… Update aborted."* while staging an update (steps 3 and 5).
- Do not re-download anything.
- Exit JVM.

**Case C: MANIFEST.MF.sig is missing**
Download MANIFEST.MF.sig from upgrade server and check the integrity. If the integrity fails, continues with `Case B` steps. The download is tried once per start; if the signature still cannot be obtained the operator sees *"Unable to obtain MANIFEST.MF signature. Startup aborted."* (or *"Failed to obtain MANIFEST.MF signature: &lt;reason&gt;"* when the download fails). The same applies to `lib/MANIFEST.MF.sig`.

**Case D: ./MANIFEST.MF.sig valid, but any of the file hash fails**
This means the MANIFEST.MF is trustworthy (server is not compromised) but the specific file(s) was tampered locally. Recovery is safe:

- Checked in step 3 for the migration artifacts in `.artifacts/` (`jre21.zip`, `migration.exe`, `rollback.exe`, `run.bat`, `_launcher.jar`).
- For each missing or failing file the progress window shows *"&lt;filename&gt; integrity check failed. Restoring from server..."* (or *"&lt;filename&gt; is missing. Restoring from server..."*).
- The file is downloaded to `.TEMP.restore/`, its hash verified, then copied into `.artifacts/`.
- Inform operator: *"Integrity restored. Please exit & restart the application manually."*
- Exit JVM. The next start repeats step 3 with the repaired files.

---

### Operator Messages

Every message an operator can see during an upgrade, as shown by the current code. AC numbers refer to the acceptance criteria of [#807](https://github.com/mosip/registration-client/issues/807). In-app messages come from `messages_<lang>.properties` (English, French and Arabic); launcher, splash-screen and native dialogs are English only. Launcher dialogs are skipped in a headless JVM (`GraphicsEnvironment.isHeadless()`, AC17) and are always written to the log.

| Where | When | Message | AC |
|-------|------|---------|----|
| In-app (`softwareUpdateHandler`) | Update found | *"A new version of the application is available. Click Update Now to install it. If you are in the middle of a registration, click Update Later and use Check Updates on the home screen when you are done."* — *Update Now / Update Later* (`UPDATE_LATER`) | AC1 |
| In-app | All downloads complete | *"The update has been downloaded. Click Restart Now to restart the application and install it. If you are in the middle of a registration, click Restart Later; the update will be installed the next time you start the application."* — *Restart Now / Restart Later* (`UPDATE_DOWNLOADED`) | AC3 |
| In-app | All downloads complete, forced update | *"The update has been downloaded and must be installed now. Click Restart Now to restart the application and install it."* — *Restart Now* (`UPDATE_DOWNLOADED_FORCED`) | AC3 |
| In-app | Download failed | *"The update could not be downloaded. Please try again, or use Check Updates on the home screen later."* (`UNABLE_TO_UPDATE`) | AC14 |
| Launcher | Root manifest signature invalid | *"Security alert: MANIFEST.MF signature invalid. Startup aborted."* | AC12 |
| Launcher | Lib manifest signature invalid | *"Security alert: lib/MANIFEST.MF signature invalid. Startup aborted."* / *"… Update aborted."* | AC12 |
| Launcher | Signature still missing after download | *"Unable to obtain MANIFEST.MF signature. Startup aborted."* (same for `lib/MANIFEST.MF`) | AC13 |
| Launcher | Signature download failed | *"Failed to obtain MANIFEST.MF signature: &lt;reason&gt;"* | AC13 |
| Launcher | Manifest missing / corrupt | *"The update manifest is missing (MANIFEST.MF). …"*, *"The update manifest appears corrupt (MANIFEST.MF). …"*, *"The client installation appears corrupt (lib/MANIFEST.MF). …"*, each ending *"Please repair or reinstall the Registration Client."* | AC5 |
| Launcher | JRE cannot be identified (neither 11 nor 21+, or `java.version` unreadable), client not yet started | *"Critical error detected. Attempting recovery..."*, then `rollback.exe` starts and shows its own dialog; if it cannot be started: *"Critical error detected, and the automatic recovery could not be started: &lt;reason&gt;. Connect the client to the network …"* | AC6 |
| Launcher | JRE cannot be identified after the upgraded client has started (`.startup-verified` exists) | *"Critical error detected. Attempting recovery..."*, then *"Downloading the Java runtime. Please wait…"* if `jre21.zip` must be downloaded; `migration.exe --repair-jre` starts and shows its own dialog; if it cannot be started: the same *"…automatic recovery could not be started…"* message | AC6 |
| `migration.exe --repair-jre` | Repair finished / not needed / failed | *"The Java runtime has been repaired (Java 21). Start the application using run.bat."* / *"…already Java 21, so there is nothing to repair. Nothing was changed."* / *"The Java runtime could not be repaired: &lt;reason&gt;"* + *"Nothing was changed"* or *"Nothing was rolled back"* + retry online or reinstall | — |
| Launcher | Preparing an update (progress window) | *"Preparing the update. Please wait…"*, *"Checking the update files…"*, *"Downloading the update (x of y MB)…"*, *"Unpacking the update…"*, *"Verifying the update files…"*, *"Unpacking Java 21…"*, *"Switching to Java 21. The application will close and restart…"* | AC1, AC7 |
| Launcher | Migration artifact failed its hash (Case D) | *"&lt;file&gt; integrity check failed. Restoring from server..."* / *"&lt;file&gt; is missing. Restoring from server..."*, then *"Integrity restored. Please exit & restart the application manually."* | AC11 |
| Launcher | App-root `run.bat` failed its hash (Case A, normal startup) | Progress window *"Checking the application files…"* then *"run.bat integrity check failed. Restoring from server..."*, then *"Integrity restored. Please exit & restart the application manually."*; if it cannot be restored, startup is aborted: *"run.bat is corrupt (integrity check failed) and could not be restored from the upgrade server: &lt;reason&gt;. Startup aborted. Connect the client to the network and start the application again; …"* | AC11 |
| Launcher | Lib update staged | *"Update ready. Please restart the application."* | AC7 |
| Launcher | Staged lib failed its hash | *"Update integrity check failed. Please restart the application to retry."* | AC7 |
| Launcher | Disk full | *"Insufficient disk space while preparing the update. Please free up space and restart."* | AC14 |
| Launcher | Other failure | *"Failed to prepare the update: &lt;reason&gt;"* (Java 11) / *"Update failed: &lt;reason&gt;"* (Java 21) / *"Failed to start the application: &lt;reason&gt;"* | — |
| Splash screen (`ClientPreLoader`) | `lib/` file failed its hash (Case A) | *"&lt;file&gt; integrity check failed. Restored from server."* per file, then *"Integrity restored. Please exit & restart the application manually."*, or *"Some files could not be restored from the server. Please exit & restart the application to retry."* when a file could not be restored — status *"Starting Registration Client : Restart Required"* | AC11 |
| Splash screen | Unlisted file in `lib/` | *"Unrecognized files were removed from lib. Please exit & restart the application manually."* | AC11 |
| `migration.exe` | Success | *"JRE migration complete. Please start the application using run.bat."* | — |
| `migration.exe` | Failure | *"Migration could not be completed: … Please restart the application to finish the migration."* (JRE already swapped) or rollback starts; *"Migration failed: … Rollback could not be started: …"* | — |
| `rollback.exe` | Completion / failure | See step 4a | — |

---

## Edge Cases & Scenarios

### Scenario 1: Partial Migration Failure During migration.exe
**Context:** `migration.exe` is executing but fails mid-way — e.g., `jre/` has been deleted but `jre21_temp/` rename failed, or a file copy error occurred.

**Handling:**
- `migration.exe` detects the failure condition: `jre11/` backup exists AND `jre/` is missing or not yet the new JRE.
- `migration.exe` auto-invokes `rollback.exe`.
- `rollback.exe` restores application to previous state, including the previous `lib/` and `./MANIFEST.MF` from the old updater's backup (see step 4a for full details).
- Operator is shown rollback completion dialog and starts `run.bat` manually to return to the pre-migration state. The previous application starts and offers the upgrade again through the *"Update now / Update later"* prompt.

### Scenario 2: Migration Succeeds, But Operator Has Not Restarted Yet
**Context:** migration.exe completes successfully (`jre/` is now Java 21, `lib/` has only `_launcher.jar`, `.TEMP/` has new JARs), but operator hasn't started the application yet.

**Handling:**
- On next operator-initiated start via `run.bat`:
  - `run.bat` copies `.TEMP/*` → `lib/`
  - `_launcher.jar` detects JRE 21, versions match → normal startup
  - Step 6 cleanup runs (removes `jre21_temp/`, `run.bat_jre11`, `migration.exe`, `rollback.exe`, `.artifacts/`); the `jre11/` backup is removed on a later start, once this start has reached the login screen

### Scenario 3: Operator Force-Kills During migration.exe Execution
**Context:** Operator kills the process while migration.exe is mid-execution. State may be inconsistent (e.g., `jre11/` backed up but `jre/` partially populated).

**Handling:**
- On next operator-initiated start:
  - `_launcher.jar` detects JRE version via `System.getProperty("java.version")`
  - If JRE is still 11 (rename of `jre21_temp/` → `jre/` did not complete):
    - `jre21_temp/` likely still exists → step 3 skips re-unzip, proceeds to copy exes and run `migration.exe` again (idempotent)
  - If JRE is already 21 (the swap completed but the remaining steps did not) → nothing is rolled back, and `migration.exe` is **not** run again (the launcher starts it only on Java 11). The steps it did not finish are covered on this start instead:
    - `lib/` reset: `run.bat` copies the staged `.TEMP/` into `lib/`, so the versions match and the launcher starts normally (step 6). Previous-version jars left in `lib/` are removed by `ClientPreLoader` as unrecognised files. If nothing was staged, the versions differ and the launcher downloads the lib (step 5).
    - `run.bat` restore: step 6's root-file check finds that `run.bat` does not match the root manifest and restores it (Case A).
  - If JRE reports an inconsistent/unknown version (or its version cannot be read):
    - Show error dialog: *"Critical error detected. Attempting recovery..."*
    - `_launcher.jar` verifies `rollback.exe` against the root manifest (restoring it from `.artifacts/` or the server if needed), starts it and exits.
    - `rollback.exe` restores `jre11/` → `jre/` and the previous version, and shows its completion dialog confirming the recovery.
    - If the upgraded client has already started (`.startup-verified` exists), rollback is not safe, so the launcher verifies `jre21.zip` and `migration.exe` instead (downloading them if needed) and starts `migration.exe --repair-jre`, which replaces only `jre/` ([JRE repair](#jre-repair-after-the-upgraded-client-has-started)).
  - If `jre/` is missing (killed after `jre/` was moved to `jre11/` but before `jre21_temp/` was promoted), `run.bat` cannot start Java, so the launcher cannot show any dialog. The operator runs `rollback.exe` by hand, which moves `jre11/` back to `jre/` and restores the previous version.


### Scenario 4: Upgrading from 1.3.0 (already on Java 21) to 1.4.0
**Context:** Already on 1.3.0 (Java 21) — upgrading to 1.4.0.

**Handling:**
- `./MANIFEST.MF` version is 1.4.0, `lib/MANIFEST.MF` version is 1.3.0 → versions differ
- JRE is 21 → takes lib-only update path (step 5)
- Downloads `lib/MANIFEST.MF` + `.sig` → `.TEMP/`, verifies signature
- Starts resumable download of `lib.zip` → `.TEMP/lib.zip`
- Unzips `.TEMP/lib.zip` → `.TEMP/`
- Prompts operator to restart
- On restart: `run.bat` copies `.TEMP/*` → `lib/`, versions match, normal startup, `ClientPreLoader` verifies hashes

### Scenario 5: Disk Space Exhaustion During Unzip
**Context:** `jre21.zip` unzips to `jre21_temp/` but disk space runs out mid-way.

**Handling:**
- Unzip throws an exception in `_launcher.jar` (step 3 is where `jre21.zip` is unzipped, not `migration.exe`).
- `_launcher.jar` shows an error dialog: *"Insufficient disk space while preparing the update. Please free up space and restart."* and exits JVM. The same message is shown when the disk fills during a download (the downloader checks the free space first).
- On next restart, `_launcher.jar` detects JRE is still 11:
  - The partial unzip is left in `jre21_temp.partial/` (never `jre21_temp/`) — step 3 deletes it and re-attempts the unzip.
  - If disk space still insufficient → same error dialog, exit.
  - If unzip succeeds → continues with `migration.exe` as normal.
- If `migration.exe` was already running when disk exhaustion hit: `migration.exe` detects incomplete `jre21_temp/` and auto-invokes `rollback.exe`.
- `rollback.exe` restores `jre11/` → `jre/`, removes `jre21_temp/`, restores `run.bat_jre11` → `run.bat`, restores the previous `lib/`, `db/` and `./MANIFEST.MF` from the backup, cleans `.TEMP/` and `.artifacts/`.

### Scenario 6: .UNKNOWN_JARS Collision with Migration Files
**Context:** An old .UNKNOWN_JARS file lists jre21.zip as unknown

**Handling:**
- ClientPreLoader processes .UNKNOWN_JARS entries before _launcher.jar Initialization
- Only files from old MANIFEST.MF (not in new 1.3.0 MANIFEST.MF) are marked unknown
- jre21.zip, _launcher.jar are NEW entries → not marked unknown
- registration-client.jar OLD entry → may be marked unknown if not in new manifest
- Worst-case: if registration-client.jar is deleted early by ClientPreLoader, the next restart simply goes straight to `_launcher.jar`.

---

## #807 Acceptance Criteria

How each acceptance criterion of [#807](https://github.com/mosip/registration-client/issues/807) is met. All are implemented.

| AC | Requirement | Where it is described | Implemented in |
|----|-------------|-----------------------|----------------|
| AC1 | Artifacts downloaded to `.artifacts/`, resumable, background, with progress | Changes to `softwareUpdateHandler`, Phase 1 | `SoftwareUpdateHandler`, `ResumableDownloader` (services), `HeaderController` |
| AC2 | Handler only downloads and updates `./MANIFEST.MF` | Key invariant | `SoftwareUpdateHandler` |
| AC3 | Restart prompt only after all downloads; no auto-restart | Phase 1, Operator Messages | `HeaderController.promptRestartAfterUpdate` (`UPDATE_DOWNLOADED`, *Restart Now / Restart Later*) |
| AC4 | `_launcher.jar` `Initialization` is the only entry point | Phase 2 step 1, Post-Migration | `registration-launcher` (`Main-Class`); no `main()` in `registration-client.jar` |
| AC5 | Root manifest signature verified before any decision | Step 2 | `StartupEvaluator`, `SignatureVerifier`, embedded `provider.pem` |
| AC6 | Version compare and path selection | Step 2 | `StartupEvaluator` |
| AC7 | Lib-only patch path | Step 5, Scenario 4 | `LibUpdater` |
| AC8 | `run.bat` applies `.TEMP/*`; `ClientPreLoader` verifies hashes | Step 5, Post-Migration | `run.bat` (`configure.sh`), `ClientSetupValidator`, `ClientIntegrityValidator` |
| AC9 | Dual manifest contract | Dual MANIFEST.MF Strategy | `ManifestCreator`, `configure.sh` |
| AC10 | `lib.zip` always on demand; nothing downloaded straight to `lib/` | Phase 1 note, Post-Migration | `LibUpdater` |
| AC11 | Case A: re-download to `.TEMP/`, re-verify, inform operator, placed on restart | Case A, Case D | `lib/` files: `ClientSetupValidator` → `ClientPreLoader`; root files: `RootFileRestorer`; migration artifacts: `JreMigrationStager` |
| AC12 | Case B: security alert, no re-download, exit | Case B | `Initialization` |
| AC13 | Case C: download missing `.sig`, verify, else Case B | Case C | `Initialization.handleSignatureMissing` / `handleLibSignatureMissing` |
| AC14 | All upgrade downloads resumable | Steps 3 and 5, P10, N13 | `ResumableDownloader` (launcher and services) |
| AC15 | Cleanup on first matched-version start | Step 6 | `MigrationCleaner` |
| AC16 | Pipeline signs both manifests, root has no `lib.zip`, `lib.zip` bundles `lib/MANIFEST.MF` | T5 | `configure.sh`, `ManifestSigner` |
| AC17 | Headless-safe dialogs | Operator Messages | `LauncherDialogs` |

Implementation differences from the ticket wording:
- **AC11, root files:** a failing file is staged in `.TEMP.restore/`, not `.TEMP/`, because `run.bat` copies everything in `.TEMP/` into `lib/`. The launcher places it in the app root on restart, as the ticket requires. A missing `run.bat` is placed at once, because without it the operator could not restart. If the server cannot be reached, startup is aborted with a message that `run.bat` is corrupt (or missing) and the client must go online to restore it: a file that fails its hash is never trusted, even offline.
- **AC7:** `lib.zip` is downloaded to `.TEMP.zipstage/` and unpacked to `.TEMP.extract/`, which becomes `.TEMP/` only once every file has verified, so `run.bat` never applies a half-staged update.

Beyond #807 (JRE migration): on a JRE that cannot be identified, the launcher shows *"Critical error detected. Attempting recovery..."* and starts a verified `rollback.exe` (Scenario 3, N7), or, once the upgraded client has started, a verified `migration.exe --repair-jre` (N22).

## Tasks

All tasks below are implemented in the current code. Open items are listed under [#807 Acceptance Criteria](#807-acceptance-criteria).

### T1: `softwareUpdateHandler` Changes
- [x] Change artifact download target from `lib/` to `.artifacts/` with resumable download support
- [x] Implement background download with progress indication
- [x] Prompt operator to restart only after all `.artifacts/` downloads complete

### T2: `_launcher.jar` — New Module
- [x] Create new Maven module `registration-launcher` compiled with `--release 11` and `--target 11`
- [x] Implement `Initialization` class with `main()` as entry point (remove `main()` from `registration-client.jar`)
- [x] Implement `./MANIFEST.MF` signature verification using embedded public key
- [x] Implement `./MANIFEST.MF` vs `lib/MANIFEST.MF` version comparison
- [x] Implement JRE version detection via `System.getProperty("java.version")`
- [x] Implement JRE 11 migration path (step 3): artifact copy/verify, `lib.zip` download, unzip, exe copy, `run.bat` backup, launch `migration.exe`
- [x] Implement JRE 21 update path (step 5): `lib/MANIFEST.MF` download & verify, `lib.zip` resumable download, unzip to `.TEMP/`
- [x] Implement step 6 cleanup logic (post-migration artefact removal)
- [x] Remove the `jre11/` backup in step 6 once the migrated client has started successfully (`.startup-verified`) and the launcher runs on the migrated Java 21 `jre/`
- [x] Implement Case A for application-root files (`run.bat`): verify on normal startup, restore to `.TEMP.restore/`, place on restart (a missing `run.bat` is placed at once)
- [x] Implement `JOptionPane`-based operator dialogs for all error, info, and prompt states
- [x] Implement `GraphicsEnvironment.isHeadless()` guard for headless environments
- [x] Enforce: no imports from `registration-client.jar` or any Java 21 JAR in migration code paths
- [x] Add unit tests for all branching logic (JRE version detection, version comparison, file state checks)

### T3: `migration.exe` — New Native Executable
- [x] Implement idempotent JRE backup: `jre/` → `jre11/` (skip if already exists)
- [x] Implement idempotent JRE promotion: `jre21_temp/` → `jre/` (unzip from `.artifacts/jre21.zip` if `jre21_temp/` missing)
- [x] Implement `lib/` cleanup and `_launcher.jar` + `run.bat` restore from `.artifacts/`
- [x] Implement failure detection and auto-invocation of `rollback.exe`
- [x] Implement operator dialog on success: *"JRE migration complete. Please start the application using run.bat."*
- [x] Implement `--repair-jre`: replace an unidentifiable `jre/` from the verified `.artifacts/jre21.zip` after the client has started, without rolling back (`JreRepairLauncher`, `upgrade.RepairJre`)

### T4: `rollback.exe` — New Native Executable
- [x] Implement idempotent JRE restore: `jre11/` → `jre/`
- [x] Implement `jre21_temp/` cleanup
- [x] Implement `run.bat` restore from `run.bat_jre11`
- [x] Implement `.TEMP/` cleanup
- [x] Restore the previous `lib/`, `db/` and `./MANIFEST.MF` from the old updater's backup (`<mosip.reg.rollback.path>/<version>_<date>/`) when back on Java 11; remove `.UNKNOWN_JARS` and the 1.3.0 `./MANIFEST.MF.sig`
- [x] Refuse to run `rollback.exe` or `migration.exe` once the upgraded client has started (`.startup-verified`); check `migration.exe`'s inputs before changing anything
- [x] Compare JRE versions with "older than Java 21", so a later JRE is never treated as the Java 11 one
- [x] Write the pre-1.3.0 `run.bat` when `run.bat_jre11` is missing and `run.bat` is the Java 21 one
- [x] Implement operator dialog on completion (with a distinct message when no backup was found)
- [x] Verify `./MANIFEST.MF` is either untouched or identical to the restored backup copy

### T5: Server-Side / Build Pipeline
- [x] Update `configure.sh` to sign `./MANIFEST.MF` and produce `./MANIFEST.MF.sig`
- [x] Update `configure.sh` to sign `lib/MANIFEST.MF` (bundled inside `lib.zip`) and produce `lib/MANIFEST.MF.sig`
- [x] Update upgrade server manifest structure: `./MANIFEST.MF` lists `jre21.zip`, `migration.exe`, `rollback.exe`, `run.bat`, `_launcher.jar` only — no `lib.zip`
- [x] Bundle `lib/MANIFEST.MF` inside `lib.zip`
- [x] Zip all files under `lib/**` as `lib.zip` and should be hosted from upgrade server.
- [x] Build `migration.exe` and `rollback.exe` as part of the 1.3.0 and should be hosted from upgrade server.
- [x] Write `Java-Version` (the bundled JRE's `JAVA_VERSION`) as a main attribute of both manifests, before signing

### T6: `ClientPreLoader` Changes
- [x] Remove `main()` entry point from `registration-client.jar`
- [x] Verify hash verification loop still works correctly against `lib/MANIFEST.MF` post-migration

---

## Test Scenarios

### Positive Scenarios

| # | Scenario | Expected Outcome |
|---|----------|-----------------|
| P1 | Fresh `<1.3.0` client detects 1.3.0 on upgrade server | The `<1.3.0` handler downloads the artifacts into `lib/` (old behaviour) and prompts restart; `_launcher.jar` copies them to `.artifacts/` in step 3 |
| P2 | Operator restarts after P1 | `_launcher.jar` detects JRE 11, downloads `lib.zip`, unzips to `.TEMP/`, launches `migration.exe` |
| P3 | `migration.exe` runs successfully end-to-end | `jre/` is Java 21, `lib/` has `_launcher.jar`, `.TEMP/` has new JARs, operator prompted to start |
| P4 | Operator starts application after P3 | `run.bat` copies `.TEMP/* → lib/`, `_launcher.jar` detects JRE 21, versions match, cleanup runs, `ClientPreLoader` starts normally; once the login screen loads the client writes `.startup-verified`, and the next start removes the `jre11/` backup |
| P5 | Client already on 1.3.0 (Java 21), upgrade server has 1.4.0 | `softwareUpdateHandler` downloads new `./MANIFEST.MF` and artifacts to `.artifacts/` in the background, then shows *"The update has been downloaded…"* with *Restart Now / Restart Later* |
| P6 | Operator restarts after P5 | `_launcher.jar` detects JRE 21, version diff triggers step 5, `lib.zip` downloaded and unzipped to `.TEMP/`, operator prompted to restart |
| P7 | Operator restarts after P6 | `run.bat` copies `.TEMP/* → lib/`, versions match, normal startup, `ClientPreLoader` verifies all hashes |
| P8 | Operator manually runs `rollback.exe` after successful migration but before first restart | JRE restored to Java 11, `run.bat` restored, `lib/` and `./MANIFEST.MF` restored from the previous-version backup (no `_launcher.jar`), `.TEMP/` and `.artifacts/` cleaned. `migration.exe` and `rollback.exe` removed after the dialog is closed. `run.bat` starts the previous application with no automatic download or migration; *"Update now / Update later"* is offered from the next start (or at once via *Check Updates*), and *Update now* upgrades again |
| P9 | `./MANIFEST.MF.sig` is missing on startup | `_launcher.jar` downloads `.sig` from server, verifies successfully, proceeds normally |
| P10 | `lib.zip` download interrupted mid-way, operator restarts | Resumable download resumes from last byte, completes successfully |

### Negative Scenarios

| # | Scenario | Expected Outcome |
|---|----------|-----------------|
| N1 | `./MANIFEST.MF` signature is invalid (Case B) | Error dialog shown, JVM exits, nothing re-downloaded |
| N2 | `lib/MANIFEST.MF` signature is invalid during step 5 (Case B) | Error dialog shown, JVM exits, no `lib.zip` download attempted |
| N3 | App-root `run.bat` hash fails on a normal startup but `./MANIFEST.MF.sig` is valid (Case A) | `_launcher.jar` shows *"run.bat integrity check failed. Restoring from server..."*, re-downloads it to `.TEMP.restore/`, verifies the hash, then *"Integrity restored. Please exit & restart the application manually."*; on restart it copies the verified `run.bat` to the app root. A missing `run.bat` is placed in the app root at once. During step 3 the same check runs on `.artifacts/run.bat` (Case D) |
| N3a | App-root `run.bat` hash fails and the upgrade server is unreachable | Error dialog says `run.bat` is corrupt (or missing), could not be restored, and the client must be connected to the network to restore it; startup is aborted and the JVM exits |
| N4 | `lib/` JAR hash fails on startup (Case A) | `ClientPreLoader` re-downloads the JAR to `.TEMP/` and re-verifies it; the splash screen shows *"&lt;jar&gt; integrity check failed. Restored from server."* and *"Integrity restored. Please exit & restart the application manually."*; `run.bat` copies it to `lib/` on restart |
| N5 | `migration.exe` fails mid-execution (e.g. disk full during `jre/` rename) | `migration.exe` auto-invokes `rollback.exe`; JRE restored to Java 11; operator prompted |
| N6 | Operator force-kills process during `migration.exe`; JRE still reads as 11 on next start | `_launcher.jar` re-enters step 3, `jre21_temp/` still present so unzip skipped, `migration.exe` re-invoked (idempotent) |
| N7 | Operator force-kills process during `migration.exe`; JRE reads as unknown version on next start | `_launcher.jar` shows *"Critical error detected. Attempting recovery..."*, verifies `rollback.exe` against the root manifest (restoring it if needed), starts it with `--wait-pid` and exits; `rollback.exe` restores the previous JRE and version and shows its completion dialog |
| N7a | As N7, but no verified `rollback.exe` can be obtained (offline, no valid local copy) | Error dialog: the automatic recovery could not be started; connect to the network and start again, or reinstall. JVM exits; nothing is run |
| N8 | Disk space exhaustion during `jre21.zip` unzip in `_launcher.jar` | *"Insufficient disk space while preparing the update. Please free up space and restart."*, JVM exits; on next restart the partial `jre21_temp.partial/` is deleted and the unzip retried |
| N9 | Disk space exhaustion during `jre21.zip` unzip inside `migration.exe` | `migration.exe` auto-invokes `rollback.exe`; state restored |
| N10 | `.artifacts/` deleted by operator between download and restart | `_launcher.jar` detects missing artifacts in step 3, re-downloads `lib.zip` and re-copies migration exes from `lib/` (1.3.0 transition) or treats as fresh start |
| N11 | `registration-client.jar` marked in `.UNKNOWN_JARS` and deleted by `ClientPreLoader` before `_launcher.jar` runs | On next restart `_launcher.jar` is sole entry point, proceeds with migration as normal |
| N12 | `rollback.exe` invoked when `jre11/` backup does not exist | `rollback.exe` skips JRE restore step, still cleans `.TEMP/`. If `jre/` is still Java 11, it removes `.artifacts/`, restores `run.bat` if the backup exists, and restores the previous `lib/`, `db/` and `./MANIFEST.MF`; if `jre/` is not usable, see N20. Shows completion dialog |
| N15 | `rollback.exe` runs on Java 11 but the previous-version backup folder is missing | JRE and `run.bat` restored; `lib/` and `./MANIFEST.MF` left as they are; dialog says the previous version could not be restored and that starting `run.bat` retries the upgrade |
| N13 | Network lost during `lib.zip` resumable download | Download pauses; on next restart (or reconnect) resumable download continues from last byte |
| N16 | `rollback.exe` run by hand after the upgraded client has started (`.startup-verified` exists) | Refused: *"Rollback is not available…"*; nothing changed, including `.TEMP/` and `.artifacts/` |
| N17 | `migration.exe` run by hand after the upgraded client has started | Refused: *"…already been migrated to Java 21… Nothing was changed."*; `lib/` intact |
| N18 | `migration.exe` run by hand on Java 21 after the step 6 cleanup but before the first successful start (no `.artifacts/`, no marker) | Refused before any change (*"Migration could not start: … Nothing was changed."*); `lib/` intact, no rollback |
| N19 | `jre/` is a later JRE (Java 22+) from a future update | Treated like Java 21: `migration.exe` does not back it up as `jre11/`, `rollback.exe` neither restores the previous application over it nor triggers on it |
| N20 | `rollback.exe` runs with no `jre11/` and `jre/` missing, unreadable or a version other than 11 or 21+ | Previous application not restored (`lib/`, `db/`, `./MANIFEST.MF` and `run.bat` unchanged; `run.bat_jre11`, `jre21_temp/` and `.artifacts/` kept for recovery); dialog says the Java runtime is missing or damaged and asks to reinstall |
| N21 | `rollback.exe` finds a `jre11/` that is not Java 11 (damaged, emptied or another version) | `jre11/` is not moved, so `jre/` is kept (a working Java 21 stays usable); continues as N12/N20 depending on `jre/`; dialogs say no *usable* Java 11 backup was found |
| N22 | JRE cannot be identified after the upgraded client has started (`.startup-verified` exists) | Launcher shows *"Critical error detected. Attempting recovery..."*, verifies (or downloads) `jre21.zip` and `migration.exe`, starts `migration.exe --repair-jre --wait-pid` and exits; `jre/` is replaced from the verified zip, `jre.broken/` deleted; `lib/`, `db/`, `run.bat` unchanged; no rollback |
| N23 | As N22, but offline with no verified `.artifacts/jre21.zip` | Error dialog: the automatic recovery could not be started; connect to the network and start again. Nothing is run or changed |
| N24 | `migration.exe --repair-jre` with a `jre21.zip` that fails its root-manifest hash, or that does not contain the required Java version | Refused; `jre/` untouched; dialog says the runtime could not be repaired and nothing was changed |
| N25 | `rollback.exe` / `migration.exe` run after the swap but before `run.bat` has flattened `jre/jre/` | `jre/` is recognised as Java 21 (nested `release`), so it is not treated as broken |
| N14 | Upgrade server returns invalid signature for `./MANIFEST.MF.sig` (MITM scenario) | Signature verification fails (Case B), startup aborted, no files downloaded or overwritten |
