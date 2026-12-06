# SuzukiScope handover

State on 2026-12-04, written for continuing development on a new laptop; environment notes updated 2026-12-06 for WSL. It collects everything
that previously lived only on the old machine (local notes, setup, secrets locations, open work).
Release process details are in [.github/copilot-instructions.md](.github/copilot-instructions.md);
history is in [CHANGELOG.md](CHANGELOG.md).

## Current state

- Latest release: **1.6.36-alpha (101)** on the Google Play **internal** track (see CHANGELOG.md for 96–101).
- Version 95 adds the last-successful-interface Android Auto reconnect behaviour and test-data icon.
- Version 95 reconnect UX: startup offers Retry / Stay disconnected; staying disconnected persists that choice. AA Connect uses the last successful hardware interface when test data is active; its icon shows `T` while test data is polling. The last Bluetooth address is retained separately and preselected in the picker.
- Branch `main` is the only branch. Private repo: no Jira,
  commit and push directly to `main`, Conventional Commit messages, UK English.
- Core tests: run `./gradlew :core:jvmTest`; the VIN-gated `21 34` reader is covered by `odometerRefreshReadsOnlyTable34AfterVinIsAvailable`.

## New laptop setup

0. **Environment**: development now runs natively in WSL2 (Ubuntu) at `~/git/SuzukiScope`, with
   Claude Code sessions started there (not from Windows via `wsl.exe` / `\\wsl.localhost`). Use Linux
   paths and bash throughout. Windows is only needed for the Bluetooth COM port (probe bridge, see
   [tools/probe/README.md](tools/probe/README.md)), reached through WSL interop (`powershell.exe`).
   `%UserProfile%\.wslconfig` has `networkingMode=mirrored`, which the probe bridge relies on.
   Windows drives are at `/mnt/c` etc.; Google Drive (`G:`) isn't mounted by default:
   `sudo mkdir -p /mnt/g && sudo mount -t drvfs G: /mnt/g`.
1. **JDK 21**: `sudo apt install openjdk-21-jdk-headless` (in use, `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`).
   The release script uses `JAVA_HOME`, else `~/.local/jdk/jdk-21*`, else `/usr/lib/jvm/java-21-openjdk*`.
2. **Android SDK**: platform `android-36`, build-tools `34.0.0`, platform-tools, cmdline-tools.
   Create `local.properties` (gitignored) with `sdk.dir=/path/to/android-sdk` (WSL: `/home/paul/android-sdk`).
   Toolchain: Gradle 8.14.4 (wrapper), AGP 8.5.0, Compose MP 1.7.0, Gradle Play Publisher 3.12.1.
   The AGP/compileSdk 36 warning and Car App deprecation warnings are known and harmless.
3. **Play publishing key** (secret, never commit): Google service-account JSON for
   `pj-publisher@pj-sz-vuewer.iam.gserviceaccount.com`. Keep it at `~/.keys/SuzukiScope.json`
   (the default in `androidApp/build.gradle.kts`); elsewhere set `PLAY_SERVICE_ACCOUNT_JSON`.
   Copy it across securely or create a new key in Google Cloud for the same service account.
4. **Signing**: `androidApp/release.keystore` and `debug.keystore` are committed deliberately, with
   their passwords in `androidApp/build.gradle.kts`. Keep using them, or Play rejects the upload key.
5. **Git auth**: done in WSL via `gh auth login`; `origin` is the plain HTTPS URL. If not done already,
   **revoke** the personal access token the old checkout's `origin` URL embedded.
6. **Proxy**: the old laptop sat behind a local proxy (`HTTPS_PROXY=http://localhost:3128`). The release
   script passes `HTTPS_PROXY` to Gradle's JVM automatically; without a proxy, leave it unset.
   Symptom of a missing JVM proxy: Play upload fails with `Error getting access token ... Connect timed out`.
7. **Gitignored vendor files** (not ours to redistribute): `reference/sz-viewer/sz-viewer.jar`
   (SZ Viewer, 2026-10-13 build, obfuscated) and optionally `reference/original-release/`.
   Copy manually if you need them; decompile with CFR (output was `/tmp/szv-src`, not kept).

## Everyday commands

```bash
./gradlew :core:jvmTest :androidApp:compileDebugKotlin --no-daemon --offline --console=plain
./gradlew :androidApp:assembleDebug
python3 scripts/release_internal.py --dry-run   # read-only release preflight
python3 scripts/release_internal.py             # prompts for notes, tests, builds, uploads after typed confirmation
```

The release script bumps the patch version and code, updates `CHANGELOG.md` and the Play notes,
runs core tests, then publishes. A test failure stops before Play is contacted; rerun to retry the
same prepared version. It does not commit; commit and push after a successful upload.
Store listing changes: `./gradlew :androidApp:publishReleaseListing --rerun-tasks`.

## Working agreements with Paul

- Don't build, publish or bump the version until Paul explicitly confirms.
- When he shares an idea, discuss it first. For UI/behaviour changes, propose options and let him pick.
- Every reply that builds/publishes states: built + published, version name and code, track, commit hash.
- Keep uncertain decoders labelled `Unconfirmed:` or `(estimated)`; never present them as verified.
- The full field catalogue (`core/src/jvmMain/resources/suzuki-fields-catalog.json`) must ship with every
  entry disabled (`FieldCatalogLoaderTest`). Enable new default gauges in `FieldRegistry.withExampleDefaults`.
- Module reads go through `ReadOnlyServices` (21, 22, 1A). The read-only rule itself was lifted on
  2026-12-05; confirm each new write command with Paul before it is sent to the car.

## Vehicle and adapter facts

- Car: 2020 Swift Sport ZC33S, MED17 ECU, modified (upgraded turbo + tune), so never use factory curves.
  VIN `JSAAZC33S00117221`; ECU part 33980-68R0. CAN only; every K-Line module answers `BUS INIT: ERROR`.
- Engine ECU 0x7E0 rejects OBD mode 01; all live data comes from Suzuki `21 00` (210 bytes, ~5 Hz max).
  Speed is byte 42 (whole km/h). Decoded offsets include the `61 xx` header.
- Answering CAN modules: ABS/ESP 0x261 (`21 00`, 55 bytes), BCM 0x271, IPC (instrument cluster) 0x274,
  power steering 0x263, CSW (combination switch) 0x79A.
- Adapters: Vgate vLinker FD+ over Bluetooth is now the working adapter. iCarsoft/iCar Wi-Fi (SSID `V-LINK`, single client) previously worked but swallows the
  next command after a timed-out request (needs ~1.5 s drain + `AT` check if reverting).
- Gear ratios (rpm per km/h): 1st ~127, 2nd 72.5, 3rd 53.8, 4th 40.8, 5th 32.3, 6th 28.0.
- Android Auto: dashboard is a `GridTemplate` of pre-rendered bitmaps (`GaugeIcon`, `GMeterIcon`);
  `HOST_COLUMNS = 5` is a deliberate assumption for the single target head unit.

## Open work and next steps

1. **G-meter** now uses the two ABS sensors only: `Lateral G` (byte 20) and `Longitudinal G` (byte 13),
   checked against the 2026-12-04 drive (yaw x speed r = 0.90; speed slope r = 0.87). The speed-based
   estimate is removed. The dot is drawn opposite to the sensor sign on both axes (seen inverted in the
   car); logged values keep the sensor sign. Not yet built for Android or checked in the car.
2. **BCM unit settings (module 0x271)**. 3-step A/B/C read on 2026-12-03 with distance and temperature
   units changed together. A and B identical; C changed: `21 00` offset 41 `DA→DB` (bit 0),
   `21 08` offset 61 `00→04` (bit 2), and `0x81→0x82` at `21 D1` offset 68, `21 D2` offsets 17 and 21,
   `21 D3` offset 7. Repeat with one setting changed per sequence to tell distance from temperature.
   The IPC (0x274) also changed `21 01` offsets 11–12 and `21 02` offsets 6 and 14–18 in the same session;
   offsets 6/16 look like counters or status.
3. **Laptop live probing** was discussed: a laptop on the adapter (Wi-Fi/Bluetooth serial) with a small
   ELM327 script would make repeated BCM/ABS table reads faster to analyse. Not built yet.
4. Startup Play update check needs testing on a Play-installed device.
5. The reconnect selection-generation guard (`AppState`) has no dedicated race tests.
6. Android Auto: lowering `DashboardCarScreen` refresh further is untested on the head unit.
7. Power-limit analysis continues in `reference/POWER_LIMIT_ANALYSIS.md` and
   `reference/ENGINE_2100_FIELD_FINDINGS.md` (Paul wants unknown engine fields chased and tracked there).

## Data and logs (not in the repo)

- Phone exports: Documents/SuzukiScope (CSV logs, connection logs, ECU and module snapshots).
  Android Auto crash logs: Documents/SuzukiScope/Debug/<date>/ (needs Config > Logs on).
- Paul's copies are in OneDrive `LOGS` (`Weekend Logs`, `Logs`, `New_logs_raw`).
  The 2026-11-21 09:45 session is another car; exclude it.
- Module scan archive: OneDrive `LOGS/modules.zip` (2026-12-03: BCM A/B/C, ABS, IPC A/B/C, CSW,
  ECU snapshot, connection logs).
- Phone-local state per VIN: vehicle name + ECU mileage profile (`vehicle-profiles.json`) and learned
  power references (`power-references.json`), app-private storage.
- On successful CAN connect, `1A 90` reads VIN, then `21 34` refreshes just the odometer before the
  connection is declared ready; failure is non-fatal. The full ECU snapshot remains a manual action.
- Android Auto gauge units now render as a separate smaller line; RPM is suppressed when the gauge
  label already says RPM. History graph units appear once. Config's unit/module/warning columns are
  equal-width; tapping a module glyph explains the module; engine uses a mechanical gear glyph.
- The relative-boost tile changes its label to `Vacuum` below 0 bar. This does not change the stored
  field name or CSV column.

## Protocol research notes

- SZ Viewer deep dive (2026-11): CAN reply-id rule ported to `Elm327Client.canResponseId`; tables from
  `reference/extract_szv_tables.py` + `merge_szv_tables.py` (379 fields, bit/enum decodes).
- DTC: KWP read `18 00 <group>` for groups 0000/4000/8000/C000/FF00/FFFF, clear `14 <group>`;
  UDS read `19 02 FF`, clear `14 FF FF FF`. Engine clear `14 FF 00` worked (`7F 14 78` then `54 FF 00`);
  NRC 22 on clear means the engine must be stopped.
- Active tests exist in SZ Viewer (`30 <id> 07 <mask> <state> 00 00`, release `30 <id> 00`); not built.
- Reply timing on the iCar Wi-Fi: ~112 ms + 0.41 ms/byte (`21 00` ~200 ms); keep `ATST10`.
