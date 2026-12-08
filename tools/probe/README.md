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
| `pedals [--seconds 120] [--modules BCM --tables 08]` | Read-only (one `21` table): prints every byte that changes while you press pedals/switches; bytes that move by themselves in the first 6 s are ignored. |
| `balance [--cyl 1,2,3,4] [--rounds 4]` | **Writes to the engine ECU:** cuts each injector in turn (about 1.2 s, always released) while reading rpm from `21 00`; reports the mean rpm dip per cylinder. The order rotates each round. Warm engine, idle, parked. Writes `balance.csv`. |
| `speed` | Read-only: times `21 00` reads from the ABS and engine in several ways (as the app does, expected frame count, fewer switching commands, `STPX`) and reports which is quickest and whether replies stayed complete. Ignition on is enough; about a minute. Writes `speed.txt`. |
| `memcheck` | Read-only: does the engine ECU allow memory reads (service `23`)? A few one- or four-byte reads, no session change or security access. Ignition on is enough; about a minute. Prints `OPEN`, `LOCKED`, `UNCLEAR` or `REFUSED` and writes `memcheck.txt`. |
| `ioreport` | Sends only `30 0B 01` and `30 0B 02` (report state / conditions of the injector output) to the engine ECU; nothing is operated. |
| `check` | Run first: confirms the bridge, the adapter (`ATI`, `ATRV`) and the car (VIN) all answer. Exits non-zero otherwise. |
| `discover [--modules 261,7E4]` | Read-only presence check: sends `1A 87` (else `21 00`) to every CAN id in the field catalogue and prints the `--modules` list of those that answer, so `sweep` doesn't spend ~3.5 min timing out on an absent module. |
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

## Full ignition-on sweep (prepared 7 Dec 2026, read-only, about 15 min)

Goal: one complete, fresh read of every module that answers, for sorting each table into live data,
stored records, settings and calibration/ID text. Ignition on, engine off, everything else left as it is
(doors shut, lights off). Battery charger or a short run beforehand if the battery is low.

1. Start the bridge (`tools/probe/bridge.sh COMx`), then `tools/probe/probe.sh check`.
2. `tools/probe/probe.sh discover` – about 1 min; prints e.g. `Next: probe.sh sweep --modules 261,263,...`.
3. `tools/probe/probe.sh sweep --modules <that list>` – about 1 min per module.
4. `tools/probe/probe.sh ident --modules <that list>` – part, software and calibration numbers.
5. Wait about 5 minutes without touching anything, then repeat step 3. Two dumps in the same state
   separate stable bytes (settings, IDs, records) from drifting ones (sensors, counters).
6. Optional: switch the ignition off and on again, then step 3 once more (counters that step per
   ignition cycle).

Everything lands in `probe-out/<date>-discover|sweep|ident/`. Nothing is written to any module.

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

Cold start to 60 C, engine running, 6 Dec 2026: `injtest --every 30` made 11 attempts (coolant 29-60 C, oil 26-42 C,
fast idle over after the second; 810-1,300 rpm, closed loop, brake/clutch off, 14 V) and every one was `7F 30 22`.
`probe ioreport` (`30 0B 01` report state, `30 0B 02` report conditions; operates nothing) both answered `7F 30 12`,
so the ECU offers only the operate variant (`07`) and release (`00`): it won't say which condition it wants.
**Accepted** later the same day, first attempt, with the engine warm and plain idle (no revs held): `30 0B 07 80 80 00 00`
-> `70 0B 07`, release `70 0B 07`. Conditions: coolant 82 C, oil 62 C, 854 rpm (target idle 847), speed 0, load 23 %,
throttle 7 %, battery 13.9 V, closed loop, brake/clutch off, no session. The last refusal was at about 60 C coolant /
42 C oil, so the gate sits between those; the car was not revved. Next: find the threshold (coolant vs oil), then
cylinders 2-4, done: `injtest --cyl 1,2,3,4` at coolant 86-87 C / oil 67 C, 851-871 rpm, every disable `70 0B 07`
(masks 80, 40, 20, 10) and every release `70 0B 07`, each cut about 1.1 s with 0.5 s between. `fuel_status_raw` read 2 before #1
and 4 before #2-#4 (the open-loop/fuel-cut code after a cut; unconfirmed) and load rose 23 -> 30 % after cuts, as expected.
`probe balance --rounds 4` (cut order rotated each round; baseline about 855 rpm; coolant 86 C): mean rpm dip over four cuts,
#1 115, #2 114, #3 129, #4 128 rpm; single cuts ranged 102-143 rpm. #3/#4 dip about 12 % more than #1/#2, but the spread
within one cylinder is about as big (+/- 15 rpm), so it is suggestive, not proven; none is anywhere near a dead cylinder.
Reads come about 5 per second, so the true minimum can be missed; more rounds (`--rounds 10`) would tighten it.

## Pedal switches (6 Dec 2026, ignition on, engine off, `probe pedals`, read-only)

Reply indexes include the 2-byte `61 xx` header (catalogue offsets are 2 lower). Three presses each, all identical.

| Switch | Where | Behaviour |
|---|---|---|
| Clutch | engine `21 00`, byte 135 (catalogue p133) **bit 5 and bit 7** | Pressed: bit 5 sets, bit 7 sets 0.3-0.6 s later (0x20 then 0xA0). Released: both clear within one read. Both candidates are real; which is the pedal-top and which the deeper contact is unknown, so "pressed" = bit 5, "fully in" = bit 7. |
| Foot brake | engine `21 00`, byte 135 **bit 1** (+ bit 4 about 0.3 s later), byte 109 0x8F -> 0x90 | Matches the confirmed brake switch (bit 1). Bit 4 and byte 109 also follow it. |
| Handbrake | BCM (271) `21 08`, byte 50 (catalogue p48) **bit 1** | **Set (0x1A) when the handbrake is on, clear (0x18) when it is down.** The handbrake was up at the start of the run, so the baseline 0x1A is applied; the 3 s clear periods were the handbrake down. Matches catalogue `parking_brake_switch_p48b1`. |

Other bytes that move on their own with the engine off: 99/100/102 (battery voltage), 10 (oil temp), 44 (coolant), 45, 49, BCM byte 2.
`pedals --modules BCM --tables 08` reads the handbrake; the default reads the engine table.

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


## Engine outputs at warm idle (added 6 Dec 2026, writes to the car: confirm with Paul first)

Injector disable needs coolant about 80 C (accepted at 82 C, refused in all 11 attempts up to 64 C). Run these with the
engine warm and idling, parked, handbrake on. All always release; `q` + Enter stops.

| Command | What it does |
|---|---|
| `probe cutrev [--cyl 1] [--seconds 20]` | Holds an injector cut (re-sent each second) while you apply throttle. Logs rpm/throttle to `cutrev.csv`; reports the highest throttle still accepted and the state at the first refusal. Releases at rpm 3500, movement or the time limit. |
| `probe outputs [--only vvt,ocv,advance]` | VVT 4/10/16/24 deg, OCV on/off and fix ignition advance, 5 s each. `outputs.csv` logs rpm, cam byte 48 (raw), its target-actual byte 49 and advance before/during/after, to fix the cam byte's scale from the commanded angles. |
