# SuzukiScope handover

State on 2026-12-04, written for continuing development on a new laptop; environment notes updated 2026-12-06 for WSL; current state and open work refreshed 2026-12-06. It collects everything
that previously lived only on the old machine (local notes, setup, secrets locations, open work).
Release process details are in [.github/copilot-instructions.md](.github/copilot-instructions.md);
history is in [CHANGELOG.md](CHANGELOG.md).

## Current state

- In 1.6.64 (10 Dec): the one-off rebuild missed phones' older raw logs, saved as `pj-suzukiscope-raw-<stamp>`
  (no car tag) before 1.6.54; Drive's copies had been renamed, so it only showed on the phone. The one-off sort now
  also renames them to today's form with the main car's tag (`modernFileName`, marker `log-sort-v2.txt`), then the
  rebuild runs once more (marker `log-rebuild-v3.txt`). `LegacyLogs.isRawLog` still accepts the prefix in case a
  rename is refused.
- In 1.6.65 (10 Dec): drives add fuel used and economy estimated from air flow (`FuelFromAir`: 14.7 g air per g
  petrol, 12.5 above 0.2 bar boost, none on fuel cut, 745 g/L), live and rebuilt; tank-level fuel stays alongside.
  On the raw logs: 6-8 L/100 km on longer drives, 9-12 in town; the tank level disagreed 0.6-2.4x per drive (sender
  noise, slope, a refill mid-log), so a tank-to-tank receipt is the real check. Recorded runs' explanation moved to an
  info pop-up (`SectionCard(info = ...)`, `InfoPopup`), and the dyno graph's margins are sized from its labels so the
  rpm axis shows.
- In 1.6.65 (10 Dec): dyno graph has By rpm / By speed (speed by default for runs through several gears, one line
  as driven). Drives keep the odometer at start (`startOdometerKm`, from the `21 34` read at connect); a gap between
  drives beyond the distance estimate's error shows as unrecorded km. Air-flow fuel is calibrated against whole tanks
  (`FuelCalibration`): tank litres over the air-flow total of the drives between refills, only for tanks with at least
  90% of their km recorded; median of the last 5, kept within x0.8-1.3. The Drives page shows the last tank's coverage.
- In 1.6.67 (10 Dec): the 1.6.66 comparison drive (the automatic, 15 min, 6 km by speed) had engine `21 34` and
  cluster `274 21 02` equal at all 15 minute reads, both going 79,471 -> 79,477 km with the distance driven. The
  engine's copy is live, so the cluster read is removed and speed-based distance stays off (`OdometerEstimate.onSpeed`
  unused). The earlier lag was only the connect-time-only read.
- In 1.6.68 (10 Dec), header round two: Record and Share at the top right (no menu); the Vehicle line is a pill
  like the old connection chip (car icon, chevron, opens the pop-up) with Graphs and Full screen right-aligned beside
  it; a divider under it. The connection row is gone: the connect button shows the interface (Wi-Fi, Bluetooth, test
  data) in a ring coloured by state (amber spinning with a cross to cancel while connecting, green, red), the settings
  menu starts with the adapter, status and any note plus "View connection log", and a one-line warning shows only for
  errors or while waiting for the adapter's Wi-Fi. `ConnectionChip` removed. Not yet seen on a phone.
- In 1.6.67 (10 Dec), dashboard tidy from the automatic's video: one toolbar row (the connection bar takes the
  dashboard's buttons as `trailing`: record, then a menu with graphs, share and full screen); no sample count while
  recording (it pushed the buttons over the settings gear); the status line is one line and a long bracketed note
  ("turn on Location...") moves to an info pop-up (`splitStatusNote`); Vehicle details open in a pop-up of label and
  value rows (`vehicleDetailRows`: VIN, odometer, saved values) with Rename; header spacing 4/8/12 dp. Not yet
  seen on a phone.
- In 1.6.67 (10 Dec): the one-off log sort and raw-log rebuild of runs and drives (1.6.62-1.6.64: `LogTidy`,
  `LegacyLogs`, `rebuildFromLogs`, `modernFileName`, markers `log-sort-v*` / `log-rebuild-v*`) are removed; both phones
  that needed them have run them. Drives already rebuilt keep their "from a raw log" mark. The notes below on them
  are history.
- In 1.6.66 (10 Dec): the odometer was only read at connect, so the app, refill stamps and drive starts lagged the
  dashboard by the distance driven since connecting (reported on the automatic). Now `OdometerEstimate`: the `21 34`
  figure, re-read about once a minute as a hidden polled field (`engine.odometer_live`, engine module, so no extra
  switch), plus the speed-based distance since it last changed; never goes backwards within a connection. If the
  connect read fails, the saved figure is still used. Untested in the car: whether the ECU's copy moves while driving.
  For now the speed-based distance is switched off (call commented out in `trackDrive`) and the cluster's odometer
  (`274 21 02` bytes 4-6, km, Unconfirmed; `cluster.odometer_live`) is read once a minute beside the engine's, so a
  logged drive (raw replies on) shows whether the two keep in step. Shown odometer is the engine's latest read.
- Latest release: **1.6.45-alpha (110)** on the Google Play **internal** track (6 Dec 2026, commit f542421, tag
  `v1.6.45-alpha-build110`): Diagnostics tab (full scan with descriptions, scan history, shareable report,
  per-module clear), power-balance test, Config list rework, graph scales, Material icons, Back/rotation fixes,
  tag search. See CHANGELOG.md for the history.
- In 1.6.46-alpha (111, commit a4d9e46): **Parked gauges**. Only gauges in a row are shown and polled. Picked fields with no row
  sit in "Parked gauges · not shown" (this replaced "Remaining gauges", so anything there moved to Parked).
  The rest are under "All fields". + parks a field and × steps it back (row → Parked → All fields), and dragging
  moves fields between all three. The eye button is gone. Fresh installs get default rows for the default
  gauges (`FieldRegistry.DEFAULT_PLACEMENTS`).
- In 1.6.47-alpha (112, commit a395d74): Configure fields tidy-up. Settings and Logs and tools are one Settings card:
  version with Update / What's new, the no-data toggle with Re-check, three logging/testing toggles, and a folded
  "Engine ECU tools" (snapshot, power reference). The search box says "Search fields", with a counts line and an ⓘ
  help dialog. "+ Add row" sits under the last row, and an empty row's header has Remove.
- In 1.6.48-alpha (113), internal track, 7 Dec 2026, commit 84a2abd, tag `v1.6.48-alpha-build113`:
  automatic cars show the TCM's gear (engine `21 00` byte 108, R and P as letters); smaller "Peak" label; gearbox
  snapshot (Engine ECU tools, automatics only); automatic raw recordings also log TCM `21 05` at 2 Hz.
- Latest release: **1.6.68-alpha (133)**, internal track, 10 Dec 2026, commit f6f0d36, tag `v1.6.68-alpha-build133`:
  compact header, connection state on the connect button (see the 1.6.68 note). Not yet seen on a phone.
- 1.6.67-alpha (132), internal track, 10 Dec 2026, commit 155f4ff, tag `v1.6.67-alpha-build132`:
  dashboard header tidy, Vehicle pop-up, one-off log import and cluster odometer read removed (see the 1.6.67
  notes). Not yet seen on a phone.
- 1.6.66-alpha (131), internal track, 10 Dec 2026, commit a540e98, tag `v1.6.66-alpha-build131`:
  odometer re-read each minute, cluster odometer logged beside it for comparison (see the 1.6.66 note). Next: compare
  the two in a logged drive's raw log.
- 1.6.65-alpha (130), internal track, 10 Dec 2026, commit a6b03d7, tag `v1.6.65-alpha-build130`:
  air-flow fuel per drive with tank calibration and unrecorded-km flags, dyno By rpm / By speed, info pop-ups (see
  the 1.6.65 notes). Not yet checked on a phone.
- 1.6.64-alpha (129), internal track, 10 Dec 2026, commit 105b102, tag `v1.6.64-alpha-build129`:
  renames older `pj-` files and rebuilds runs and drives from them (see the 1.6.64 note above). Not yet checked on a phone.
- 1.6.63-alpha (128), internal track, 10 Dec 2026, commit 037baf3, tag `v1.6.63-alpha-build128`:
  polling priority per field, Wi-Fi lock, fewer module switches, runs and drives by car tag (the Unreleased 10 Dec
  items below). Not yet checked on a phone or at the car.
- 1.6.62-alpha (127), internal track, 10 Dec 2026, commit 817be1f, tag `v1.6.62-alpha-build127`:
  recorded runs on the Drives page, plus the one-off log sort and run rebuild below. Not yet checked on a phone.
- 1.6.61-alpha (126), internal track, 10 Dec 2026, commit 579044a, tag `v1.6.61-alpha-build126`:
  the power and torque gauge takes the power gauge's default slot; existing installs swap once (marker
  `power-torque-gauge-v1.txt`) only if the power gauge was still in place. Not yet checked on a phone.
- In 1.6.62: recorded runs moved from Diagnostics → Vehicle to the top of Diagnostics → Drives; the power
  and torque gauge's tap opens Drives.
- In 1.6.62 (only matters for phones that ran older versions; new installs skip it): once after updating, files saved by older versions move into `<car>/<Logs|Debug>/<date>`
  (`LogTidy`, marker `log-sort-v1.txt`; untagged files go to the phone's main car, the one with most drives, or `No
  VIN` without one; files from before a reinstall can't be moved),
  then runs are rebuilt from the phone's raw logs (marker `run-rebuild-v1.txt`; untagged raw logs count as the main
  car's); another car's logs come in as imported runs labelled with its tag.
- In 1.6.63 (10 Dec): runs and drives are grouped by car tag (last six VIN characters), with a car selector on
  Drives when more than one car has history. The one-off rebuild (marker `log-rebuild-v2.txt`, `LegacyLogs`) now
  rebuilds drives as well as runs, from raw-reply logs only (CSVs lack pedal and usually speed); untagged raw logs
  count as the phone's main car. "Import runs" takes shared run files (JSON, from Share) only, filed under the car
  tag the file carries. Other cars' best runs can be compared against.
- In 1.6.63 (10 Dec): per-field polling priority (Fast / Normal / Slow, field settings, with an info dialog).
  A module runs at its fastest due field's priority: fast every cycle, normal ones take turns every second cycle
  while anything is fast, slow at most every 5 s (`ModuleTurns` in `LiveDataSession`). Defaults: engine fields and
  the G-meter's ABS sensors fast, fields updating every 10 s or slower slow, the rest normal. Raw logs showed
  the automatic's engine table at 0.5-0.7 updates/s with four modules; each request ~200-300 ms plus ~50-80 ms per module
  switch. Also fixed: older saves reset outside temperature to every cycle; the catalogue's slow rate now holds
  unless the user set one (`updateEveryEdited`).
- In 1.6.63 (10 Dec), for Wi-Fi adapters (the automatic uses a Vgate iCar Wi-Fi): Wi-Fi locks (high-performance, plus
  low-latency on Android 10+) are held while connected to a Wi-Fi adapter, released on disconnect. Its 10 Dec raw log
  had a 1.2-2 s reply about every 8-9 s, evenly across modules and in normal order (slow, not failed), which fits
  phone Wi-Fi power saving/scans. Also each cycle now starts with the module the last one ended on and reads a
  module's fields together, saving one module switch a cycle. Untested at the car.
- 1.6.60-alpha (125), internal track, 10 Dec 2026, commit 95cdf90, tag `v1.6.60-alpha-build125`:
  power and torque twin-arc gauge (tap opens recorded runs), recorded full-pedal runs with a dyno-style graph and
  estimated 0-100 / 80-120 times (`core/drive/Pulls.kt`, saved per VIN in `pulls.json`), share/import runs (car tag, no
  VIN), estimated torque, power learning on settled boost above ambient + 50 kPa, gearbox fields. Not yet checked on a
  phone or in the car.
- 1.6.59-alpha (124), internal track, 8 Dec 2026, commit 9d05111, tag `v1.6.59-alpha-build124`:
  consistent Diagnostics pages and new tab icons. Not yet checked on a phone.
- 1.6.58-alpha (123), internal track, 8 Dec 2026, commit f4849cc, tag `v1.6.58-alpha-build123`:
  drive summaries, saved values in the Vehicle section, test data fix. Not yet checked on a phone.
- 1.6.57-alpha (122), internal track, 8 Dec 2026, commit 555ac68, tag `v1.6.57-alpha-build122`:
  part numbers in each Faults row. Not yet checked on a phone.
- 1.6.56-alpha (121), internal track, 8 Dec 2026, commit e5cc3e2, tag `v1.6.56-alpha-build121`:
  one Faults list with per-module read and clear. Not yet checked on a phone.
- 1.6.55-alpha (120), internal track, 8 Dec 2026, commit bf8af2f, tag `v1.6.55-alpha-build120`:
  cold colour, spoken and chime alerts, cold-engine warning, per-car log folders, power factor 1.05. Not yet checked on
  a phone or in the car.
- 1.6.54-alpha (119), internal track, 8 Dec 2026, commit 090b6a6, tag `v1.6.54-alpha-build119`:
  total trim in the default text row, short and long term trim parked, reset and row width button fixes. Not yet
  checked on a phone.
- 1.6.53-alpha (118), internal track, 8 Dec 2026, commit 6b59684, tag `v1.6.53-alpha-build118`:
  estimated power gauge in kW; power reduction shows as "Power loss". Not yet tried in the car.
- 1.6.52-alpha (117), internal track, 8 Dec 2026, commit fa95626, tag `v1.6.52-alpha-build117`:
  new default dashboard and "Reset to default", Diagnostics sub-tabs, fuel tracking setting and pump litres, update
  notice, knock event counter, alert re-arm margin, P/N flicker fix, VIN in file names. Not yet tried on a phone.
- 1.6.51-alpha (116), internal track, 8 Dec 2026, commit 60e4b57, tag `v1.6.51-alpha-build116`:
  fuel tracking (refill detection, per-VIN records, CSV export, notice, litres gauge). Not tried across a refill.
- 1.6.50-alpha (115), commit 793c5c9:
  automatic park/neutral from the gearbox lever byte, plus optional gearbox oil temperature (unconfirmed), converter
  slip, lever position and torque (estimated) gauges. Not yet tried in the car.
- 1.6.49-alpha (114), commit f3b5c7a:
  Diagnostics → **Module identity** (reads `1A 80`-`9F` part/software numbers from the engine and each CAN module,
  shareable as text) and table tags numbered per bus with single reads unnumbered (BCM, IPC, not BCM1). Also on
  `main`: the probe `discover` command.
- App layout: three tabs, **Dashboard**, **Configure fields** and **Diagnostics**. Output tests (engine
  actuator tests and the power-balance test) open from Diagnostics → Engine. Android Auto has the dashboard
  plus an Actions screen (Connect, Record, Clear codes) behind the single "…" button.
- Branch `main` is the only branch. The GitHub repo is public for now (keep secrets, tester data and the stock ECU
  file out of it). No Jira,
  commit and push directly to `main`, Conventional Commit messages, UK English. The release script commits,
  tags (`v<name>-build<code>`) and pushes each release itself.
- Tests: `./gradlew :core:jvmTest :ui:jvmTest`. Core covers the protocol, decoders and layout (the VIN-gated
  `21 34` reader by `odometerRefreshReadsOnlyTable34AfterVinIsAvailable`); `ui` covers presentation logic
  (dial ticks, tags, limit colours, output groups, the Config list and drag/drop). Nothing exercises the
  screens themselves: check UI changes on a phone before relying on them.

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
./gradlew :core:jvmTest :ui:jvmTest :androidApp:compileDebugKotlin --no-daemon --offline --console=plain
./gradlew :androidApp:assembleDebug
python3 scripts/release_internal.py --dry-run   # read-only release preflight
python3 scripts/release_internal.py             # prompts for notes, tests, builds, uploads after typed confirmation, then commits, tags and pushes
```

The release script bumps the patch version and code, updates `CHANGELOG.md` and the Play notes,
runs the core and UI tests, then publishes. A test failure stops before Play is contacted; rerun to retry the
same prepared version. After a successful upload it commits everything as `Release <name> (<code>) to internal
track`, tags `v<name>-build<code>` and pushes `main` and the tag (`--no-push` keeps it local, `--no-commit`
skips the git step). The first `:ui:jvmTest` on a new machine needs one online Gradle run to fetch test libraries.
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

**Car runs waiting (engine warm, 80 °C+ coolant, idling, parked, handbrake on; confirm each write with Paul):**
- `probe cutrev` (hold an injector cut while applying throttle), then `probe outputs` (VVT 4/10/16/24°, OCV
  on/off, fixed ignition advance; also settles the byte-48 cam scale). Start `tools/probe/bridge.sh`, then
  `probe.sh check`. Runbook: tools/probe/README.md, "Engine outputs at warm idle".
- The exact coolant threshold for injector cuts (accepted at 82 °C, refused up to 64 °C); the app greys them
  below 80 °C until it's known.
- First per-module clear from the app (the BCM holds one code), and the in-app power-balance test.
- Which clutch bit (byte 133 bit 5 or bit 7) is which contact.

**Automatic gearbox module read (needs the automatic car; all read-only):**
- Engine `21 00` byte 108 is the TCM's gear (2026-12-07 drive) and the app now uses it. Other automatic-specific bytes
  are tracked in reference/ENGINE_2100_FIELD_FINDINGS.md, "Automatic-specific bytes (tracker)".
- The TCM (`7E1`) has only had `21 05` read; the drive logs so far hold no TCM replies at all (only `7E0 2100`,
  `261 2100`, `271 2108`). Paul has no laptop access to the automatic car, so the sweep is done **in the app**:
  Diagnostics → Vehicle → Engine ECU tools → "Save every gearbox table to a file" (shown only when the TCM answered at connect).
  It pauses polling, tries `21 00`–`21 FF` on `7E1` plus the `1A` identifiers (read-only), and saves
  `suzukiscope-gearbox-snapshot-<id>.txt` to Documents/SuzukiScope. Ask the owner to run it in P, engine idling.
- Recordings (option B): when an automatic is recorded with "Save raw replies with recordings" on, the app also
  reads `7E1 21 05` at 2 Hz (`withGearboxTable` in DashboardViewModel.kt), so the raw file holds the whole table.
  SZ Viewer already maps 37 fields in it (shaft speeds, selector sensors, solenoid and TCC currents, paddles, brake,
  reverse lamp); bytes 6–8, 13–17, 46–51 and 54–108 are unmapped. Use it to confirm lock-up (engine rpm vs input
  shaft), the real ratio (input vs output shaft) and byte 108's 8 = R, 9 = P. Gearbox oil temperature is not in
  SZ Viewer's `21 05` map (its "At Temp" is in `21 01`, which this car refuses); look in the unmapped bytes and in
  any extra tables the gearbox snapshot finds. Ask the owner for a recording with lever changes P/R/N/D, brake held.
- Laptop alternative if the car is ever available: `probe.sh sweep|ident|services --modules 7E1`, then
  `probe.sh watch --modules 7E1 --tables <answering> --seconds 600` with lever-change markers.

**Module discovery (manual car, laptop):** full sweep done 7 Dec, see reference/MODULE_SWEEP_FINDINGS.md.
- ABS `21 80`-`87` look like odometer-stamped intervention records with four wheel speeds (52,029 and 52,037 km).
  After the next drive or two, `probe.sh sweep --modules ABS` and compare: a new record dates what triggers them.
- Live data in ABS `00`, PS `08`, cluster `01`/`02`, BCM `00`/`08` needs a `watch` during a drive. This is the next
  laptop session: `probe.sh watch --modules 7E0,261,263,274,271 --tables ...` for about 20 minutes, then correlate
  each byte with speed, rpm and G (wheel speeds, steering angle, yaw, fuel level are the likely finds).
- Module part/software numbers and the stock-file comparison (ori = 33980-68R1 / 10SW023196, the car is 68R0 /
  10SW023195) are in the same findings doc. No public data on the body-module part numbers; SZ Viewer has no
  part-specific lists for them.
- Writes, security access and hidden settings are parked until Paul raises them again.
- Automatic's snapshot and lever-check drive received 7 Dec 17:28 (findings doc). Byte 108 = 9 is P **or** N;
  TCM `21 05` byte 83 tells them apart. Recordings read `21 05` at
  about 0.7 Hz, not the 2 Hz asked for. Park/neutral now reads `21 05` byte 83 (released in 1.6.50).
  New candidates (findings doc): gearbox oil temp byte 6, coolant 59, engine rpm 50-51, torque, lock-up slip. Fields
  `at.oil_temp` (Unconfirmed) and `at.converter_slip`, `at.lever_position`, `at.torque` (estimated) added, disabled (1.6.50). The 8 Dec 08:07 drive covered
  park/neutral, the start temperature (byte 6 confirmed), paddles (bit 4 up, bit 5 down) and D to temporary manual.
  Still wanted: a second gearbox snapshot after a few days. `at.oil_temp` is no longer labelled
  "Unconfirmed:" (1.6.52), and a lever change holds the old letter instead of flashing "P/N" (`ParkNeutralGear`,
  1.6.52, not tried in the car).
  Also in 1.6.52: "Check for updates" now says a newer build is published (from the online CHANGELOG.md) when Play
  offers nothing, with Open Play Store; the repo split must keep that file publicly readable.
  Also in 1.6.52: a new default dashboard (`DEFAULT_LAYOUT` in FieldRegistry; most important gauges on the right,
  nearest the driver) for new installs only, plus Settings > Dashboard layout > "Reset to default" for anyone else. On an
  automatic, gearbox oil temperature takes battery voltage's place while that is untouched. Gauges new to an existing
  install are no longer placed on its dashboard. Outside temperature
  defaults to a 60 s update rate, and the G-meter still greys out when lateral G isn't a gauge. Not tried on a phone.
- **Page consistency (in 1.6.59):** Diagnostics pages all use `SectionCard` (single cards don't fold); the output
  screen is titled "Output tests"; tab icons are gauge, sliders and car.
- **Drives and last-read values (in 1.6.58):** `DriveTracker` (core/drive) builds drives from engine
  `21 00` replies (a drive ends 2 min after the engine stops or goes quiet; under 0.3 km is dropped) and keeps each
  car's last fuel, battery and long term trim, saved in `drives.json`. Diagnostics has a Drives tab, a notification
  follows each drive, and the dashboard's Vehicle section shows the saved values and peak kW. Also: the test data
  option now drops test data when off, and Engine ECU tools no longer folds.
- **Module identity (in 1.6.57):** part and software numbers moved from the Vehicle tab into each Faults row (open
  a row, Read IDs). Kept per VIN in `module-ids.json` (`SavedModuleIds`); Scan all can read them too ("Also read part
  and software numbers"), and Share can include them. CAN modules addressed on their own only.
- **Faults screen (in 1.6.56):** one list (Engine first, then answering modules), each row with Read, Clear and its
  own last-read time. A single read or clear replaces only that module's entry in the latest saved scan of the same
  car (`DtcScanReport.withModule`; a clear keeps `clearedCodes`). Scan all / Clear all run the modules in turn. The
  separate Engine and Other modules cards and the "Scan modules" probe button are gone; ticking "Include modules that
  didn't answer" re-tries silent ones.
- **In 1.6.55:** temperature gauges show blue below a per-field "Cold below" limit (engine oil and water 70 °C,
  gearbox oil 50 °C). Each field's critical alert can use the engine light, a chime and/or speech, played as navigation
  audio (car speakers over Android Auto; not yet heard in the car). "Engine cold" is spoken when oil is below its cold
  limit and RPM or boost passes its "Limit while engine is cold" (4,000 rpm, 0.5 bar). Saved files go in
  `Documents/SuzukiScope/<last six of VIN>/Logs|Debug/<date>` (`No VIN` without one); older files are not moved.
- **In 1.6.54:** total fuel trim is in the default text row (was parked); short and long term trim are parked and
  absolute boost no longer is. The text row fills slots 1-5 with the sixth open. Reset now places outside temperature
  even if another variant of it had been picked, and the row width − / + buttons are narrower (+ was cut off).
- **Power (estimated), in 1.6.53:** `engine.power_estimate` = air flow (g/s) x 1.05 kW (0.96 up to 1.6.54) (`PowerEstimate`), median of
  three replies, 0 on fuel cut. It takes mass air flow's place on the default dashboard (air flow parked). A rule of
  thumb. 1.05 fits Paul's Feb 2024 dyno without its 13% ambient correction (~127 kW), within ~7% from 3,500 to 6,000 rpm.
- **Read speed (to try in the car):** with the G-meter on, a round is about 470 ms: ABS `21 00` ~170 ms (8 frames), engine
  ~150 ms (31 frames), ~50 ms of `AT` switching per module. `tools/probe/probe.sh speed` times the alternatives; the app
  is unchanged until its results are in.
  The automatic's recordings of 7-8 Dec are slower (~300-350 ms per read, ~1.2 s per round; Paul says a Wi-Fi adapter,
  no connection log to confirm). Cheap Wi-Fi adapters have dropped when pushed, so any speed-up is to apply only to an
  adapter that proves it can (answers `STI`, over Bluetooth), keeping the 50 ms pause and falling back on a bad reply.

**Fuel tracking (released in 1.6.51):** `core/fuel/FuelTracker.kt` smooths engine `21 00` byte 101 (37 L tank) and
logs a refill when a session's settled level is 5 L or more above the saved one. Records are per VIN in the vehicle
profile; each refill writes the whole list to `suzukiscope-fuel-<VIN end>-<id>.csv`. The CSV isn't read back. Not yet tested across a real refill.
Since then (1.6.52): a "Fuel tracking" setting (off by default; the litres gauge works regardless), Diagnostics
sub-tabs Faults / Vehicle / Fuel, Engine ECU tools moved from Settings to Vehicle, and tapping
a refill enters the pump litres (Paul never fills to full, so it only corrects the amount and the next tank's start).
Also in 1.6.52: every generated log, snapshot, CSV and crash file carries the last six characters of the VIN before
its date stamp (`carFileName`); the multi-car power reference export and files with no VIN don't.
Also in 1.6.52: a disabled "Knock events (estimated)" field counting sudden >= 3 degree timing pulls at settled full
boost (`PowerLimitValues.knockEvent`), reset after 5 minutes without engine replies. Replaying Paul's logs: 5 with the
booster reference (17 and 21 Nov only), 7 with a learned one; stricter than the offline analysis (15).
Also in 1.6.52: a critical alert (and the lamp) re-arms only after the reading drops 3% of the gauge scale
below the threshold (`isCritical`).

**App checks:**
- 1.6.43–1.6.50 UI changes (Parked gauges, Settings card, Peak label, gearbox snapshot) and 1.6.49's Module
  identity card have only been compile- and unit-tested; check them on the phone and in the car.
- Play visibility: Paul didn't see 107/108 on the phone at first although the Play API showed them released;
  recheck on the device.

**Later, before a wider tester rollout (Paul's call, 6 Dec 2026):**
- **Split the repo.** `ftj2006/SuzukiScope` is currently **public** on GitHub; Paul wants some parts private and
  will split the repo later. Until then, don't add anything sensitive (tester data, tokens, keys) to it.
- **In-app feedback → GitHub Issues** (chosen over email and Sentry). A "Send feedback" form in Configure fields →
  Settings (Bug/Idea, text, optional connection log with the VIN masked, optional screenshot) posts to a small
  Cloudflare Worker, which opens an issue in a **private** repo (e.g. `SuzukiScope-feedback`) using a fine-grained
  token held only as a Worker secret, and rate-limits each phone. Also needs a Play data-safety line. For crashes,
  check Play Console Android vitals first; add Sentry only if crashes slip through. Not started.

**Earlier notes (some may be done; verify before acting):**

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

- Phone exports: `Documents/SuzukiScope/<car>/Logs/<date>/` (CSVs) and `.../Debug/<date>/` (connection logs, ECU and
  module snapshots, Android Auto crash entries; those need Config > Logs on).
- Paul's copies are in Google Drive `SuzukiScope` (re-sorted 2026-12-08), laid out like the phone: one folder per car,
  named by the last six VIN characters, holding `Logs/<date>/`, `Debug/<date>/` and `Dyno/`, with a `<name>.txt`
  saying whose car it is. Paul's is the folder with `Paul.txt`; leave the others out of analysis of Paul's car.
  `No VIN/` holds untagged files. A car's own photos and ECU file are in its `Reference/` (never commit the ECU file);
  the top-level `Reference/` holds published ZC33S dyno graphs. The K14C service manual is in a separate Drive folder,
  `Swift Sport K14C Manual Reference`.
- Phone-local state per VIN: vehicle name + ECU mileage profile (`vehicle-profiles.json`) and learned
  power references (`power-references.json`), app-private storage.
- On successful CAN connect, `1A 90` reads VIN, then `21 34` refreshes just the odometer before the
  connection is declared ready; failure is non-fatal. The full ECU snapshot remains a manual action.
- Android Auto gauge units now render as a separate smaller line; RPM is suppressed when the gauge
  label already says RPM. History graph units appear once. Config shows each field's read as a tag
  (ENG1, ENG2, BCM1...); amber means it adds a read to every cycle; tapping it explains the read.
- The relative-boost tile changes its label to `Vacuum` below 0 bar. This does not change the stored
  field name or CSV column.

## Protocol research notes

- SZ Viewer deep dive (2026-11): CAN reply-id rule ported to `Elm327Client.canResponseId`; tables from
  `reference/extract_szv_tables.py` + `merge_szv_tables.py` (379 fields, bit/enum decodes).
- DTC: KWP read `18 00 <group>` for groups 0000/4000/8000/C000/FF00/FFFF, clear `14 <group>`;
  UDS read `19 02 FF`, clear `14 FF FF FF`. Engine clear `14 FF 00` worked (`7F 14 78` then `54 FF 00`);
  NRC 22 on clear means the engine must be stopped.
- Active tests (`30 <id> 07 <mask> <state> 00 00`, release `30 <id> 00`) are built: Diagnostics → Engine →
  Output tests. Injector cuts (`30 0B`) need a warm engine; everything else answered cold.
- Other modules clear with the same `14 FF 00`, sent to the selected module only (as SZ Viewer does).
- Reply timing on the iCar Wi-Fi: ~112 ms + 0.41 ms/byte (`21 00` ~200 ms); keep `ATST10`.
