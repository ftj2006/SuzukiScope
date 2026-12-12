# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Overview

**SuzukiScope** is a Kotlin Multiplatform Android app for diagnostics on Suzuki vehicles via ELM327 adapters. The codebase is a from-scratch reimplementation of a proprietary protocol (not standard OBD-II), reverse-engineered from decompiled sources. It's a personal project (the GitHub repo is currently public; Paul plans to split out private parts later) with direct commits to `main`, published to Google Play's internal track. See [HANDOVER.md](HANDOVER.md) for setup, working agreements, and open work.

## Architecture

**Modules:**
- **core/** — JVM-only Kotlin library. Protocol layer: KWP2000/CAN framing, ELM327 AT-command client, field request/decode definitions (588-field catalogue), DTC session, live-data polling. No Android dependencies; testable offline.
- **ui/** — Shared Compose Multiplatform UI (Dashboard, Configure fields and Diagnostics screens, Output tests, gauges). Used by both phone app and Android Auto.
- **androidApp/** — Android app itself (phone UI + Android Auto Car App Service), packaged as **SuzukiScope**. Handles: Android permissions, Bluetooth/Wi-Fi connections, background services, Android Auto integration.

**Key architectural facts:**
- **Field catalogue**: the full 588-field catalogue (`core/src/jvmMain/resources/suzuki-fields-catalog.json`) ships with every entry **disabled**. New default gauges are enabled only in `FieldRegistry.withExampleDefaults`. This is enforced by `FieldCatalogLoaderTest`.
- **Module services are read-only** by design (`ReadOnlyServices`): only services 21 (ReadDataByLocalIdentifier), 22, and 1A are exposed by this guard (module writes are allowed since 2026-12-05, see Working Agreements).
- **VIN-gating**: on successful CAN connect, `1A 90` reads the VIN, then `21 34` refreshes just the odometer before the connection is ready. Failure is non-fatal.
- **Test data**: when active, Android Auto Connect uses the last successful hardware interface; the test-data icon shows `T` while polling. Last Bluetooth address is retained separately and preselected in the picker.
- **Android Auto** dashboard is a `GridTemplate` of pre-rendered bitmaps; `HOST_COLUMNS = 5` is a deliberate assumption for the target head unit.

## Common Commands

```bash
# Build and test
./gradlew :core:jvmTest :ui:jvmTest :androidApp:compileDebugKotlin --no-daemon --offline --console=plain
./gradlew :core:jvmTest                      # Run core tests (VIN-gating covered by odometerRefreshReadsOnlyTable34AfterVinIsAvailable)
./gradlew :ui:jvmTest                        # UI logic tests (dial ticks, tags, Config list/drag)
./gradlew :ui:jvmTest --tests '*ScreenPictures*' -Pscreens  # Draw the phone screens to ui/build/screens; look at them after a layout change
tools/car-screen/car-screen.sh               # Android Auto from a phone in a window (setup: tools/car-screen/README.md)
./gradlew :androidApp:assembleDebug          # Build debug APK (outputs to androidApp/build/outputs/apk/debug/)

# Release (read .github/copilot-instructions.md for full details)
python3 scripts/release_internal.py --dry-run # Preflight check only
python3 scripts/release_internal.py           # Full release (bumps version, runs tests, commits, tags, pushes after confirmation; the Release action uploads)
```

The release script updates `CHANGELOG.md` and Play notes, runs the core and UI tests, then commits, tags `v<name>-build<code>` and pushes; the pushed tag starts `.github/workflows/release.yml`, which builds and uploads to the internal track (`gh run watch` to follow it; it needs the `PLAY_SERVICE_ACCOUNT_JSON` secret). Test failure stops before anything is committed; the local tests are skipped when the pushed HEAD already passed the Check workflow. `--no-push` holds back; `--upload-here` uploads from this machine instead.

## Working Agreements with Paul

- **Do not build, publish, or bump the version without explicit confirmation.** Every reply stating a build/publish includes: version name + code, track, and commit hash.
- **Discuss changes before implementing:** UI/behaviour changes warrant options + Paul's selection.
- **Keep uncertain decoders labelled** `Unconfirmed:` or `(estimated)`; never present them as verified.
- **Field catalogue**: every entry must ship disabled. Enable new defaults only in `FieldRegistry.withExampleDefaults`. Enforced by `FieldCatalogLoaderTest`.
- **Module writes**: the read-only rule was an early AI suggestion, not Paul's requirement; Paul lifted it on 2026-12-05. Confirm each new write command with him before sending it to the car.

## Vehicle & Adapter Facts

- **Car**: 2020 Swift Sport ZC33S (VIN `JSAAZC33S00117221`), MED17 ECU, CAN only. Never use factory curves (car is modified).
- **Engine ECU 0x7E0** rejects OBD mode 01; all live data via Suzuki `21 00` service (210 bytes, ~5 Hz max). Speed is byte 42 (whole km/h, offset decoded).
- **Responding CAN modules**: ABS/ESP 0x261, BCM 0x271, IPC 0x274, power steering 0x263, CSW 0x79A.
- **Adapter**: Vgate vLinker FD+ over Bluetooth is now the working adapter. iCarsoft Wi-Fi (SSID `V-LINK`) previously worked but swallows the next command after timeout; needs ~1.5 s drain + `AT` check if reverting.

## Key Files & References

- [HANDOVER.md](HANDOVER.md) — detailed setup, secrets, open work, protocol research.
- [.github/copilot-instructions.md](.github/copilot-instructions.md) — release process.
- [reference/SUZUKI_PROTOCOL_CUSTOMIZATIONS.md](reference/SUZUKI_PROTOCOL_CUSTOMIZATIONS.md) — full protocol breakdown: why Suzuki differs from OBD-II, custom services, DTC framing.
- [reference/FIELD_NOTES.md](reference/FIELD_NOTES.md) — real-car & adapter testing results (timing, stability rules).
- [CHANGELOG.md](CHANGELOG.md) — version history and feature notes.

## Conventions

- **Commits**: Conventional Commit messages, UK English. Direct commit to `main` (no Jira). The repo is public for now: keep secrets and tester data out of it.
- **Kotlin**: 2.0.21, Gradle 8.14.4, AGP 8.5.0, Compose MP 1.7.0. Known harmless warnings: AGP/compileSdk 36, Car App deprecation.
- **JDK**: 21 required (apt `openjdk-21-jdk-headless`). Release script uses `JAVA_HOME`, else `~/.local/jdk/jdk-21*`, else `/usr/lib/jvm/java-21-openjdk*`.
- **Environment**: runs natively in WSL2 (`~/git/SuzukiScope`); use Linux paths and bash, not `wsl.exe`/PowerShell wrapping. Windows-only pieces (Bluetooth COM bridge) go through `powershell.exe` interop: `tools/probe/bridge.sh COMx`.
