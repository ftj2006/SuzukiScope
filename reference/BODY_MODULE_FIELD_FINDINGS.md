# Body module findings (ZC33S, read-only work, 2026-12-04/05)

## Modules seen
| Module | Address | Part numbers (SZ Viewer) | Probe |
|---|---|---|---|
| BCM (CAN) | 0x271 | 36775-53RD*/36775-53RA | 16 tables |
| IPC (CAN) | 0x274 | 34110-68RC*/34110-52R0 | 28 tables |
| ABS/ESP (CAN) | 0x261 | 56100-53R3*/56100-52RA | 28 tables |
| PS (CAN) | 0x263 | 31390-68R0*/31390-53R0 | 2 tables |
| CSW (CAN) | 0x79A | 37210-74PA*/37210-74PA | 2 tables |
| **SRS (CAN-UDS)** | not yet known | 38910-52RA*/38910-52R0 | **not tried; not in our catalogue (future work)** |
| HVAC | 0x272 | not listed by SZ Viewer | no answer, climate on or off |

SRS is the airbag module: reads only, no tests or code clearing.

## Field candidates (unconfirmed)
- BCM `21 08` offset 48: bit 4 right indicator, bit 5 left, bit 6 hazards.
- IPC `21 02` offsets 4-6 (counting the `61 02` header), 24-bit big-endian: **odometer in km**. On the automatic (10 Dec, 6 km logged)
  it matched engine `7E0 21 34` bytes 16-18 at every one of 15 minute reads and both stepped with the distance driven. Read `00CB82` = 52,098 km on 5 Dec, matching engine `21 34`; `00CB47` = 52,039 km on 4 Dec. Offset 6 was
  first logged as the distance unit because it went 82/81 with the km/miles switches; that is the odometer's low byte,
  most likely rounding through miles (it has read 52,097 since, one under the engine's 52,098).
- Temperature unit: no BCM or IPC byte followed a change and revert.
- The BCM `21 D1`-`D3` and IPC `21 01` offsets 11-12 changes from the earlier units experiment drift on their own.

## BCM values SZ Viewer shows (table view)
Outside temperature, battery voltage, LED illumination contrast, auto light sensor, vehicle and engine speed,
driver and passenger door, auto light, front fog, door key lock/unlock, door lock, door unlock, key reminder,
headlight, tail light, driver seatbelt, brake fluid level, parking brake, charge light.

## Open
- BCM holds one trouble code (1/1), not yet recorded.
- SZ Viewer offers no Output control for the BCM (only for the engine), so it gives no door-lock command.

## Engine output controls seen in SZ Viewer (2026-12-05) - to map later
Commands not yet extracted. These actuate hardware: using them needs a separate explicit decision.

| Output | Control |
|---|---|
| Fix ignition advance | On |
| Fuel pump; MI lamp; radiator fan A, B; OCV control; air bypass valve; high pressure fuel pump | On/Off |
| Radiator fan C | 0..2 |
| EVAP (purge) valve | 0..100 % |
| VVT control | 4..24 deg CA |
| Wastegate valve | 10..90 % |
| Disable injector #1-#4 | On/Off (#1 type not visible in the screenshot) |

## SZ Viewer output commands (decompiled 2026-12-05 from W1-2026-10-29) - NOT tested on this car

Service 0x30: operate `30 <id> 07 <mask> <state> 00 00`, release `30 <id> 00`.

**These body outputs belong to SZ Viewer's K-Line BCM (address 0x5A), not the CAN BCM (0x271) fitted here.**
Whether 0x271 accepts them is unknown. Sending any of them is a write and needs a separate explicit decision.

| Output | Operate |
|---|---|
| All door lock | `30 02 07 08 01 00 00` |
| Unlock driver door | `30 02 07 08 02 00 00` |
| Unlock rear door | `30 02 07 08 04 00 00` |
| Unlock passenger door | `30 02 07 08 08 00 00` |
| Rear end door open | `30 02 07 80 80 00 00` |

On/off outputs (state = mask for on, 00 for off), as id/mask: hazard 00/80, dome light 00/40, alarm indicator 03/80,
warning buzzer 03/40, rear wiper 03/08, horn 03/04, rear defogger 03/02. No mirror output found.

## Community leads (unverified)
- ZC31S (2009) raw CAN frames on id 0x3D8 lock/unlock the doors:
  https://github.com/DillFletch/Suzuki-Swift-Sport-ZC31S-CAN-ReverseEngineering
- ZC33S speed-lock add-on wired to lock/unlock lines (TAUTLK-01), wiring sheet:
  https://www.p-c-p.co.jp/datalib/TAUTLK/tautlk-swift-zc33.pdf
- No ZC33S CAN or 0x30 door-lock command found.

## Lock test on CAN BCM 0x271 (2026-12-05)
Default session, ignition on, engine off. 30 02 07 08 01 00 00 -> 7F 30 12; release 30 02 00 -> 7F 30 12.
NRC 12 = sub-function not supported or invalid format. No session change was tried.
Second attempt: 10 03 (extended session) -> 7F 10 12, so the lock command was not sent. Stopped there; no other sessions or IDs tried.

## Passive bus capture at the OBD port (2026-12-05)

`probe listen` (ATMA, silent) for 110 s, ignition on, while doing remote lock, unlock, mirror fold and unfold
about 10 s apart. Run `probe-out/20261205-123522-listen`. Bluetooth can't keep up with the full bus, so the
adapter overflowed about every 0.4 s; the probe restarted monitoring each time (261 restarts, 9.8k frames).

- 42 IDs seen, all powertrain/chassis broadcast: 114-1EF (engine, ABS, steering at roughly 10 ms),
  2A0-3E8 at about 100 ms, and 500 carrying the VIN in three parts (`75 01`.., `75 02`.., `75 03`..).
- Leaving out rolling counters and checksums, **no clean frame changed when the doors locked or the mirrors
  folded**. All 2A0-3E8 payloads stayed the same apart from their counters.
- Conclusion: the gateway doesn't pass body-bus broadcasts (door lock, mirror) to the OBD connector. The BCM
  answers diagnostics here, but its normal traffic stays on the body side. Seeing lock and mirror frames
  would mean tapping the body CAN behind the gateway (for example at the BCM connector). Probing from the
  OBD port can't do that.

## Engine output control confirmed (2026-12-05)

SZ Viewer's K14C engine output list (decompiled class list `kcz`) uses the same framing as its body
outputs: operate `30 <id> 07 <mask> <state> 00 00`, release `30 <id> 00`, default session, engine ECU 7E0.

| Output | id | Operate (on / off) |
|---|---|---|
| Fix ignition advance | 01 | `30 01 07 80 80 00 00` |
| Fuel pump | 02 | `30 02 07 80 <80/00> 00 00` |
| MI lamp | 06 | `30 06 07 80 <80/00> 00 00` (tested) |
| Radiator fan A | 07 | `30 07 07 E0 <state> 00 00` |
| Radiator fan B | 07 | `30 07 07 80 <80/00> 00 00` |
| OCV control | 09 | `30 09 07 00 80 00 <state>` |
| Wastegate valve | 0D | `30 0D 07 40 00 <duty> 00` |
| High pressure fuel pump | 0E | `30 0E 07 <state> 80 00 00` |

EVAP purge (04) and air bypass (0D) use other builders; not decoded yet.

`probe enginetest` (ignition on, engine off, lamp lit for the bulb check): `30 06 07 80 80 00 00` -> `70 06 07`,
`30 06 07 80 00 00 00` -> `70 06 07` and the lamp went **out**, `30 06 00` -> `70 06 00` and it came back on.
So the probe's output-control path works, and the CAN BCM's 7F 30 12 means the BCM really has no output
control for that id, not that our framing was wrong.

Idea (Paul): drive the MI lamp (or another engine output) from the app as a custom warning, e.g. high oil temperature.

## Service map, BCM 271 and IPC 274 (2026-12-05, `probe services`)

Nothing written: write-type services sent as the bare service byte, security access asked for seeds only.

| Probe | BCM 271 | IPC 274 |
|---|---|---|
| `3E` tester present | `7E` positive | `7E` positive |
| `10 81/83/86/87/89/90/92/C0/FA/FB` | 7F 10 12 (all) | 7F 10 12 (all) |
| `27 01` seed | **`67 01` + 2-byte seed** (random: D068, 73C4, A988, 8BC3) | **`67 01` + 2-byte seed** (81F8) |
| `27 03`-`27 61` | 7F 27 12 | 7F 27 12 |
| `3B` write by local id | **7F 3B 12: exists**, needs an id/data (and probably the key) | 7F 3B 80: exists, not in this mode |
| `34` request download | 7F 34 80 | 7F 34 80 |
| `18 00 FF 00` read DTCs (KWP) | 78 then `58 01 95 0A 60`: one stored code, 950A status 60 | `58 00`: none |
| `22`, `2E`, `2F`, `31`, `3D`, `23`, `35`, `19`, `17` | 7F xx 11 (not supported) | 7F xx 11 |

So both modules speak Suzuki's KWP-style dialect: read by local id (`21`), write by local id (`3B`),
one security level (`27 01/02`) with a random 16-bit seed. The dealer tool's configuration changes almost
certainly go `27 01` -> `27 02 <key>` -> `3B <id> <data>`, where the ids match the `21` tables.
The seed-to-key algorithm is not in SZ Viewer (no security-access code found) and not published.

### One wrong key (2026-12-05, `probe keytest`)
`27 01` -> `67 01 15 03`; `27 02 00 00` -> `7F 27 35` (invalid key); `27 01` straight after -> `67 01 C4 C3`.
After one failure there is no delay and a fresh seed is offered at once. How many failures trigger
NRC 36 (attempts exceeded) or a time delay (NRC 37) is not known yet.

### Lock-out rules (2026-12-05, `probe keytest`, 5 wrong keys, run `probe-out/20261205-125326-keytest`)
The first test's failure was still counted two minutes later, so the first key of this run already got
`7F 27 36` (attempts exceeded). After that every wrong key gets `7F 27 36`, then seed requests get
`7F 27 37` (time delay) for about 10 s (10.6-10.8 s each time), then a fresh seed is offered.
So the BCM allows 1 free failure, then one attempt per ~11 s. Guessing a 16-bit key against random seeds
would average 65,536 tries, roughly 200 hours with the ignition on: not practical. Whether an ignition
cycle clears the counter or the delay is untested. The key algorithm has to come from elsewhere
(a tool or device that already unlocks it, a dealer-tool trace, or the BCM firmware).

## Dealer-tool settings for this platform (service manual, 2026-12-05)

From the service manual's "Scan Tool Utility Table" (SWIFT_A2L310_A2L412_A2L414, AENLSB0A):
the complete list of settings the SUZUKI scan tool changes via the BCM `3B` write path.

**BCM (file AENLSB0AA204009):**
- Dead Lock Control Test
- Guide Me Light to Car (0/10/15/20/25 s), Guide Me Light to Home (0/10/15/20/25/30 s)
- Keyless Start System ON/OFF
- Remote Controller Battery Warning, Security Alarm, Daytime Running Light, Answer-back (outside buzzer),
  Remote Controller Area Warning, High Beam Assist: each Disabled/Active
- **Turn Signal Light 0/+1/+2/+3** (lane-change flash count 1-4)
- **Door Unlock 1 Action / 2 Action**

**Combination meter (file AENLSB0A9304005):**
- Idling Stop Fuel Conservation/Duration ON/OFF
- Oil Change Request Light reset / Active-Disabled / Normal-Severe-Optional / distance 2.5k-30k km / period 90-1095 days

**Not in either table: mirror auto-fold, and speed-sensing door lock.** Mirror auto-fold is only the
user-customization switch sequence (which Paul tried with no effect, 2026-12-05), so on this car it is not
a scan-tool-coded setting; speed-linked locking isn't offered at all. The settings that ARE dealer-coded
(turn-signal count, door unlock action, DRL, etc.) all go through the `3B` write behind `27` security.

## Can the key be derived from our data? No (2026-12-05)
Deriving or narrowing the key needs at least one valid seed->key pair; the seeds alone (random 16-bit) carry
no information about the algorithm. We have no valid pair and no tool/device that produces one, and no Suzuki
seed-key algorithm is published (searched GitHub, SDT-II, KWP2000 sources). So writing BCM/meter config from
the laptop is blocked at the security gate. What the laptop CAN still do: read the current config with `21`
and map which bytes hold these settings, for a read-only "what is my car set to" view.

## Engine output-id discovery (2026-12-05)
First attempt (`probe enginescan`, release-only `30 <id> 00`) was inconclusive: every id 00..FF returned
`7F 30 12`, because a plain release only answers positively for an id already under control, so it can't
enumerate. Reworked to send the control option with a zero mask (`30 <id> 07 00 00 00 00`) which drives
nothing but makes the ECM validate the id (70 = exists, 7F 30 31 = out of range). The authoritative list of
engine outputs remains SZ Viewer's decompiled K14C set (ids 00-0E); the zero-mask scan checks for any beyond it.

## Full engine output list + why injector-off failed (2026-12-05)
Decompiled engine output groups (classes `kcz`/`jep`), service `30 <id> 07 <mask> <state> 00 00`, engine ECU 7E0:

| Output | id | Operate | Notes |
|---|---|---|---|
| Disable injector #1 | 0B | `30 0B 07 80 80 00 00` | mask bit7 |
| Disable injector #2 | 0B | `30 0B 07 40 40 00 00` | mask bit6 |
| Disable injector #3 | 0B | `30 0B 07 20 20 00 00` | mask bit5 |
| Disable injector #4 | 0B | `30 0B 07 10 10 00 00` | mask bit4 |
| Radiator fan C | 07 | `30 07 07 C0 <state> 00 00` | |
| VVT control | 09 | `30 09 07 80 00 <deg> 00` | byte = angle, 4-24 deg CA |

**`probe injtest`: `30 0B 07 80 80 00 00` -> `7F 30 22` (conditions not correct).** The command is well-formed
and recognised; the ECM refuses it because the **engine must be running** (cylinder power-balance test).
So SZ Viewer's "Disable injector" failing while parked is expected, not a framing problem. This confirms the
output-control path works end to end; the earlier zero-mask scan's uniform `7F 30 12` was the ECM rejecting
the empty mask, not the id. Reply codes per id are only meaningful with a correct non-zero mask.
Using injector-disable for real needs the engine running; worth adding to the app later as a power-balance test.

## Injector disable still refused with the engine running (2026-12-05)
Re-ran with the engine actually running (not parked): `30 0B 07 80 80 00 00` -> still `7F 30 22` (conditions
not correct), same as parked. So engine-running alone is not the ECM's precondition for this output; some
other condition (idle vs revved, gear/brake, coolant/closed-loop state, or a session gate) is also needed.
`probe injtest` now also tries `10 03` (extended diagnostic session) on the engine ECU first — this was
previously tried only on the BCM, where it was rejected (`7F 10 12`); untried on the engine ECU. Next live
session: capture the `10 03` reply and, if accepted, re-try the disable command inside that session; if still
`7F 30 22`, note engine RPM/gear/coolant temp at the time to narrow down the real precondition.

## Output-controls screen expanded to SZ Viewer's full engine output set, read from the actual decompile (2026-12-05)

The first pass at this (above) guessed several bytes from the earlier "seen in SZ Viewer" summary table
rather than the real decompile, and got some wrong. Re-decompiled (CFR, `/tmp/szv-src`) and read every
output class's actual `b7u`/`b82`/`hcc` builder method instead of guessing. Corrected table, service
`30 <id> 07 <b1> <b2> <b3> <b4>`, release `30 <id> 00`, engine ECU 7E0:

| Output | id | Operate | Notes |
|---|---|---|---|
| Fix ignition advance | 01 | `30 01 07 80 80 00 00` | momentary only; class `ux` has no off variant at all |
| Fuel pump | 02 | on `30 02 07 80 80 00 00` / off `...80 00 00 00` | |
| EVAP (purge) valve | 04 | `30 04 07 80 00 <byte> 00` | 0-100%, byte = round(pct/100*255) |
| MI lamp | 06 | on `30 06 07 80 80 00 00` / off `...80 00 00 00` | tested |
| Radiator fan A | 07 | on `30 07 07 E0 80 00 00` / off `...E0 00 00 00` | mask E0; **was wrongly `E0 E0` in the first pass** |
| Radiator fan B | 07 | on `30 07 07 80 80 00 00` / off `...80 00 00 00` | mask 80 |
| Radiator fan C | 07 | `30 07 07 C0 <state> 00 00`, state 00/80/C0 | 3 stages (off/1/2), not on-off; mask C0 |
| OCV control | 09 | on `30 09 07 00 80 00 99` / off `...00 80 00 00` | on-byte is 0x99 (153 decimal); **was wrongly 0x80** |
| VVT control angle | 09 | `30 09 07 80 00 <byte> 00` | 4-24 deg CA, byte = round(deg/90*255), **not the raw angle** |
| Disable injector #1-4 | 0B | masks 80/40/20/10 (mask=state) | tested; unchanged |
| Wastegate valve duty | 0D | `30 0D 07 40 00 <byte> 00` | 10-90%, byte = round(pct/100*255), **not the raw percent** |
| Air bypass valve | 0D | on `30 0D 07 80 80 00 00` / off `...80 00 00 00` | shares id 0D with wastegate, different mask/builder |
| High pressure fuel pump | 0E | on `30 0E 07 80 80 00 00` / off `...00 80 00 00` | |

All of these are now in `OutputControlsScreen.kt`. Still untested on the car (only MI lamp and the
injector-disable framing are proven live); next time any of these are tried, treat it as exploratory
the same way the injector test was.
