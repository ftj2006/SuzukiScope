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
   the **Outgoing** port for the vLinker (COM4 on this laptop; COM3 is an incoming port, not the adapter).

## Each session

1. Ignition on, engine off for sweeps (watch keeps the battery busy; don't leave it for long).
2. In one WSL terminal, from the repo root, start the bridge (it runs Windows PowerShell via interop):

   ```bash
   tools/probe/bridge.sh
   ```

   It first prints which COM port it found for the paired vLinker (`Adapter: vLinker FD-Android (...) on COM4.`),
   then `COM4 open.` and `Listening on 127.0.0.1:35000`. Check the port is the vLinker before going on; pass
   it explicitly (`bridge.sh COM4`) to override. Leave it running; Ctrl+C stops it. The phone app must not be
   connected to the adapter at the same time.
3. **Confirm the connection before anything else**, in a second WSL terminal from the repo root:

   ```bash
   tools/probe/probe.sh check
   ```

   It must print the adapter id, the battery voltage and `Car: answering`. If it says the bridge can't be
   reached or there's no VIN, fix that first (wrong port, adapter asleep, ignition off).
4. Then `tools/probe/probe.sh <command>` (builds on first use).

## Commands

| Command | What it does |
|---|---|
| `check` | Run first: confirms the bridge, the adapter (`ATI`, `ATRV`) and the car (VIN) all answer. Exits non-zero otherwise. |
| `ident [--modules BCM,IPC]` | Reads `1A 80`-`1A 9F` (part and software numbers) into `ident.txt`. |
| `listen [--seconds 300] [--filter 300/700]` | Passive capture of every CAN frame the adapter sees (silent monitor, nothing sent to modules) into `bus.log`; `touch probe-out/stop` ends it. Over Bluetooth the full bus overflows the adapter, so the capture restarts itself after 1.5 s of silence (`RESTART` lines); `--filter ID/MASK` keeps only matching IDs. |
| `locktest` | **Writes to the car:** sends SZ Viewer's all-door-lock command to the BCM once, then releases it. Park first, key on you. |
| `services [--modules BCM,IPC,7E0]` | Which diagnostic services each module accepts: bare service bytes (no data), seed requests (no keys), non-programming sessions including `10 01`/`10 03`. Writes nothing. |
| `sessions [--modules IPC] [--from F2]` | Tries every session `10 01`-`10 FF` (or from `--from`) except programming (`02`, `85`); inside each accepted one, sends bare `3B`, `30`, `2E`, `31` and a seed request. Writes nothing. Stops if the module stops answering afterwards, or won't leave a session (cycle the ignition, then resume with `--from`). |
| `injtest [--cyl 1[,2,3,4]] [--session none\|03\|92] [--every 30 --seconds 1800]` | **Writes to the engine ECU:** Disable Injector (`30 0B 07 <mask> <mask> 00 00`), held 1 s if accepted, always released. Reads `21 00` before each attempt and logs RPM, coolant, oil temp, speed, load, throttle, battery, brake/clutch bits with the reply to `injtest.csv`. Never sends while the car is moving. `--every` retries until accepted; `q` + Enter or `touch probe-out/stop` ends it. Pass `--seconds` with `--every` (default limit 120 s). |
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

## Injector-disable conditions (engine ECU 0x7E0)

`30 0B` was refused with `7F 30 22` (conditions not correct) engine off and engine running (phone app,
no session). The laptop's session variant has never reached the car. Neutral, handbrake on, battery on a
charger, phone app disconnected. Injector cut sends no fuel, so it's safe for the catalyst.

1. `services --modules 7E0`: which sessions and seed levels the ECU offers (no keys, nothing written).
2. Cold start, then straight away: `injtest --every 30 --seconds 1800` and let it warm up at idle. If it
   gets accepted at some point, `injtest.csv` shows the coolant/oil temperature where that happened.
3. Fully warm (fans have cycled): `injtest`, then `injtest --session 03` and any other session step 1
   accepted (e.g. `--session 92`).
4. Warm, held at about 1,500 rpm: `injtest` again.
5. Once accepted: `injtest --cyl 1,2,3,4` for a power-balance pass (listen for an even stumble per cylinder).

Steps 1 and a full session sweep done 6 Dec 2026 (ignition on, engine off): the ECU accepts **no** session
sub-function at all (`10 01`-`10 FF` except `02`/`85` all `7F 10 12`), offers only seed level `27 01`,
answers `30` bare with `12` (usable, wrong format) in the default session and `3B`/`34` with `80`. So
`--session 03/92` can't help; the remaining variables are engine state (step 2 cold start through warm-up,
step 4 at 1,500 rpm) and the exact `30 0B` parameter bytes.

## Oil-service reminder (instrument cluster 0x274)

The cluster's `3B` (write by local id) replies `7F 3B 80`: it exists but not in the default session. It
also offers a `27 01` seed. Ignition on, engine off.

1. `sessions` (defaults to the IPC): find a session where `3B` changes to `12`/`13` (usable) or `33`
   (behind security). Only `33` everywhere means it's behind the same seed-to-key wall as the BCM.
2. Map the stored reminder: `sweep --modules IPC` before and after any reset the car allows from the
   cluster itself (owner's manual), or across days. Candidate already seen: `21 01` offset 2 and `21 02`
   offset 14 both went `99` -> `97` between 4 and 5 Dec (more likely fuel level; unconfirmed).
3. Any real write (even writing back unchanged bytes) needs Paul's go-ahead for that exact command first.

Result of step 1 (6 Dec 2026, ignition on, engine off): the cluster accepts only sessions `F1` and `F2`
(after a "response pending"); every other sub-function from `01` to `FF` (except the skipped `02`/`85`)
is refused as unsupported. In both `3B` stays `7F 3B 80`, `30` changes from `12` to `80`, `2E`/`31` are
unsupported and `27 01` still returns a seed. The cluster won't leave `F1`/`F2` on `10 81`/`10 01`; it
drops back to default on its own about 20 s after the last request (no ignition cycle needed). So no
non-programming session opens `3B`; reading the reminder (step 2) is the next useful step.

