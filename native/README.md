# Native migration tooling (Go) — `migration.exe` / `rollback.exe`

Native Windows executables for the Java 11 → 21 JRE migration (the upgrade-revamp
feature). They perform the JRE swap **outside the JVM**, because the swap
deletes/replaces the very `jre/` a running JVM would hold open (Windows locks
in-use files). `_launcher.jar` starts them and exits the JVM first.

| Output | Role | Status |
|--------|------|--------|
| `rollback.exe`  | Restore the pre-migration state after a failed/aborted migration | **Logic complete** (`cmd/rollback`; restores the previous JRE, run.bat, lib/ and MANIFEST.MF) |
| `migration.exe` | Perform the Java 11 → 21 JRE swap; `--repair-jre` replaces a broken `jre/` after the client has started | **Logic complete** (`cmd/migration`, 6 tests; auto-invokes `rollback.exe` on failure) |

## Why Go
- Single **static `.exe`, no runtime dependency** (the hard requirement — these run when the JRE is mid-swap/absent).
- File ops are stdlib (`os`, `path/filepath`); the operator dialog is a one-line `user32!MessageBoxW` syscall — no GUI toolkit.
- Cross-compiles to Windows from any OS; small, self-contained binary.
- (Comparison candidate vs GraalVM `native-image`, which keeps the language Java but adds the GraalVM + MSVC toolchain. Same logic either way.)

## Layout
Two thin `cmd/` entrypoints build the two exes; **both migration and rollback
logic live together in a single file**, `internal/upgrade/upgrade.go`.
```
native/
  go.mod
  cmd/
    rollback/        rollback.exe  - thin main(): dialog/exit/log -> upgrade.Rollback
      main.go
    migration/       migration.exe - thin main(): dialog/exit/log + invokeRollback -> upgrade.Migrate
      main.go
  internal/
    upgrade/         Migrate(base) + Rollback(base) - BOTH flows in upgrade.go
      upgrade.go
      previous.go    previous-version backup lookup + lib/ restore used by Rollback
      migrate_test.go / rollback_test.go / rollback_previous_test.go / rollback_trigger_test.go / helpers_test.go
    appenv/          resolve app root from the exe location (not CWD)
    fsops/           idempotent move/remove/clean/restore (+ CopyFile, Unzip)
    jre/             detect JRE feature version from <jre>/release
    ui/              MessageBoxW (Windows) + stdout stub (dev)
```

## `migration.exe` behaviour (design step 4)
Idempotent/resumable. Before changing anything it refuses (nothing changed) when `.startup-verified` exists — the
migrated client has already started — or when `.artifacts/_launcher.jar`, `.artifacts/run.bat` or (if it still has
to be extracted) `.artifacts/jre21.zip` is missing. "Old JRE" always means older than Java 21. Against the app root:
1. extract `.artifacts/jre21.zip → jre21_temp/` (only if missing — done first so a failed extract never destroys `jre/`)
2. back up `jre/ → jre11/` (once, only when on JRE 11). `jre11/` is kept for `rollback.exe` only. The launcher's step 6 cleanup removes `migration.exe` and `rollback.exe` on the first normal start on Java 21, and `jre11/` on a later start, once the client has started successfully on the new version
3. promote `jre21_temp/ → jre/` (delete old `jre/`, rename)
4. reset `lib/` to just `_launcher.jar` (new jars arrive from `.TEMP/` via `run.bat` on restart)
5. restore `run.bat` from `.artifacts/`
6. success dialog — **on any failure, auto-invoke `rollback.exe` and exit non-zero** (design Scenarios 1 & 5)

### `migration.exe --repair-jre` (design: JRE repair after the upgraded client has started)
Started by `_launcher.jar` (with `--wait-pid <pid>`) when the JRE cannot be identified and `.startup-verified`
exists, after it has put a verified `.artifacts/jre21.zip` and `migration.exe` in place. Works offline and
never rolls back (`upgrade.RepairJre`):
1. the required major is `./MANIFEST.MF`'s `Java-Version` (default 21); if `jre/` already is that version, nothing changes
2. `.artifacts/jre21.zip` must match its SHA-256 in `./MANIFEST.MF`, otherwise nothing changes
3. extract into `jre21_temp.partial/` and check that it is the required version, otherwise remove it and stop
4. `jre/ → jre.broken/`, extracted folder `→ jre/` (`jre.broken/` is put back if this fails), then delete `jre.broken/`
5. the zip's nested `jre/` folder is kept (`jre/jre/`); `run.bat` flattens it on the next start, as after a migration.
   `lib/`, `db/`, `run.bat` and `.startup-verified` are not touched

`jre.DetectMajor` reads `<dir>/release`, falling back to `<dir>/jre/release`, so an unflattened Java 21 is still Java 21.

## `rollback.exe` behaviour (design step 4a)
Started by `migration.exe` on failure, by an operator, or by `_launcher.jar` when the JRE in the app root
cannot be identified (design Scenario 3 / N7). The launcher passes `--wait-pid <pid>`; `rollback.exe` then
waits (up to 60 s) for that JVM to exit so `jre/` and `lib/_launcher.jar` are unlocked.

Idempotent, safe to re-run. Refuses and changes nothing when `.startup-verified` exists (the upgraded client has
already started). Against the app root:
1. `jre11/ → jre/` (skip if no backup, or if `jre11/` does not read as Java 11 — never deletes `jre/` without a usable replacement)
2. remove a stale `jre21_temp.partial/`, and `jre21_temp/` unless `jre/` is unusable (kept for repairing it)
3. only when `jre/` is Java 11: `run.bat_jre11 → run.bat`; if that backup is missing, the restored JRE is Java 11, and `run.bat` is absent or still the Java 21 script, write the pre-1.3.0 `run.bat`
4. **back on Java 11 (exactly 11): restore the previous application** from the old updater's backup
   (`<mosip.reg.rollback.path>/<version>_<date>/`, default `BackUp/`): `lib/` is replaced with the backup's
   `lib/` (no `_launcher.jar`), `db/` with the backup's `db/` (taken together with that `lib/`), `./MANIFEST.MF` is restored, and `.UNKNOWN_JARS` and the 1.3.0
   `MANIFEST.MF.sig` are removed. `run.bat` then starts the previous version, which offers the upgrade again
   through *Update now / Update later*. Without this, the launcher would re-run the migration on every start.
5. empty `.TEMP/`, remove `.TEMP.restore/` and `.artifacts/` (re-downloaded on retry — design P8 / N12 / Scenario 5);
   `.artifacts/` is kept when `jre/` is unusable, since its `jre21.zip` is needed to repair `jre/`
6. completion dialog (a different message when no backup was found, when `jre/` is still Java 21 and nothing could be restored, or when `jre/` is
   missing/unreadable/another version with no `jre11/` — then nothing from the backup is restored and the operator is asked to reinstall)
7. when the previous application was restored: after the dialog is closed, a hidden `cmd.exe` deletes `migration.exe` and `rollback.exe`
   (Windows cannot delete a running `.exe`), so the app root matches the previous version; logs and `BackUp/` are kept
8. `./MANIFEST.MF` must be either untouched, or identical to the backup copy restored in step 4; this is checked after the run

## Build + test (one step)
```powershell
./build.ps1            # go vet + go test, then build both .exe into ./dist
./build.ps1 -TestOnly  # vet + test only
```

Or by hand:
```bash
go vet ./...
go test ./...          # runs on any OS (ui has a non-Windows stub)

# build ON or FOR Windows; -H=windowsgui = no console window
go build -ldflags "-H=windowsgui" -o dist/rollback.exe  ./cmd/rollback
go build -ldflags "-H=windowsgui" -o dist/migration.exe ./cmd/migration

# cross-compile from Linux/macOS:
GOOS=windows GOARCH=amd64 go build -ldflags "-H=windowsgui" -o dist/rollback.exe  ./cmd/rollback
GOOS=windows GOARCH=amd64 go build -ldflags "-H=windowsgui" -o dist/migration.exe ./cmd/migration
```

