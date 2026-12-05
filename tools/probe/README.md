# Laptop module probe

Read-only discovery of BCM, instrument cluster (IPC) and other CAN module fields from the laptop,
using the app's own read path (`Elm327LiveDataSource.probeModuleTables` / `readModuleSnapshot`).
Only `21 xx` table reads reach the modules; `ReadOnlyServices` (21, 22, 1A) refuses anything else.
Connect also does the app's usual `1A 90` VIN read and mode 01 PID query on the engine ECU.

```
vLinker FD+ ──Bluetooth── Windows COMx ── com-tcp-bridge.ps1 (127.0.0.1:35000) ── WSL: probe
```

WSL can't open Windows COM ports, so a small PowerShell bridge relays the port to TCP. This needs
`networkingMode=mirrored` in `%UserProfile%\.wslconfig` (already set on this laptop).

## One-off setup

1. **JDK 21 in WSL**: `sudo apt install openjdk-21-jdk-headless`.
2. **Pair the vLinker with Windows**: ignition on, Windows Settings > Bluetooth & devices > Add device.
   Then find its COM port: Settings > Bluetooth & devices > More Bluetooth settings > COM Ports,
   the **Outgoing** port for the vLinker. (COM4 is the Galaxy Buds.)

## Each session

1. Ignition on, engine off for sweeps (watch keeps the battery busy; don't leave it for long).
2. In Windows PowerShell, from the repo (`\\wsl.localhost\Ubuntu\home\paul\git\SuzukiScope`):

   ```powershell
   powershell -ExecutionPolicy Bypass -File tools\probe\bridge\com-tcp-bridge.ps1 -ComPort COM5
   ```

   Leave it running. The phone app must not be connected to the adapter at the same time.
3. In WSL, from the repo root: `tools/probe/probe.sh <command>` (builds on first use).

## Commands

| Command | What it does |
|---|---|
| `ident [--modules BCM,IPC]` | Reads `1A 80`-`1A 9F` (part and software numbers) into `ident.txt`. |
| `listen [--seconds 300] [--filter 300/700]` | Passive capture of every CAN frame the adapter sees (silent monitor, nothing sent to modules) into `bus.log`; `touch probe-out/stop` ends it. Over Bluetooth the full bus overflows the adapter, so the capture restarts itself after 1.5 s of silence (`RESTART` lines); `--filter ID/MASK` keeps only matching IDs. |
| `locktest` | **Writes to the car:** sends SZ Viewer's all-door-lock command to the BCM once, then releases it. Park first, key on you. |
| `sweep [--modules BCM,IPC]` | Tries `21 00` to `21 FF` on each module (default: all five known modules), saves the answering tables to `probe-out/tables-<id>.txt` and dumps each table once. Run this first. |
| `watch --modules BCM,IPC [--seconds 300] [--tables 00,08]` | Reads the tables in a loop into `watch.csv`. Type what you're doing + Enter to drop a marker; `q` + Enter, or `touch probe-out/stop`, ends the run early (`--seconds` is the upper limit). The report lists every byte that changed (busy = counters, sensors, flashing lamps) and which bytes changed within 3 s of each marker. |
| `abc --modules BCM[,IPC]` | A, B (nothing changed), then make one change and read C; the app's `ChangeFinder` reports stable bytes that changed. Best for settings (units, auto-lock, lighting delays). |

Modules: `BCM` (271), `IPC` (274), `ABS` (261), `PS` (263), `CSW` (79A), any hex CAN id, or `all`.
Each run writes `probe-out/<date>-<command>/` with the dumps, `report.txt` and `io.log` (the raw
adapter trace). `probe-out/` is gitignored; copy what matters into
`reference/BODY_MODULE_FIELD_FINDINGS.md`.

## Suggested first session

1. `sweep` – which tables BCM, IPC, CSW and the others answer.
2. `watch --modules BCM,IPC,CSW --seconds 600`, marking one action at a time, with a few seconds
   between each: indicators L/R, hazards, side lights, dipped/main beam, fogs, wipers (each speed),
   washer, each door, boot, bonnet, lock/unlock, seat belt, handbrake, brake pedal, reverse,
   heater fan, A/C, rear demister, trip button, cluster brightness.
3. `abc --modules BCM,IPC` once per setting, one setting per sequence (distance unit, then
   temperature unit), to finish open work item 2 in HANDOVER.md.

Readings are a pass apart (roughly 100-200 ms per table), so a marker shows what changed, not exact timing.
New fields go into the catalogue disabled and labelled `Unconfirmed:` until checked on the car.
