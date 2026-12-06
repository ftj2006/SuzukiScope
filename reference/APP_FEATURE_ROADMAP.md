# SuzukiScope app roadmap & continuity (from 2026-12-05 session)

Written as a handoff. The app is a Compose-Multiplatform app with 4 tabs: **AA = Dashboard dials**
(ui/DashboardScreen.kt), History, Configure fields, DTC/diagnostics (ui/DtcScreen.kt). Connect lives in
ui/ConnectionBar.kt; record button in DashboardScreen. Probe CLI is in tools/probe.

## State at handoff
- Probe tool + discovery findings committed on branch **feat/probe-module-discovery** (2 commits; `main`
  untouched — `git checkout main && git merge --ff-only feat/probe-module-discovery` to advance it).
- G-meter true-longitudinal change is the first commit on that branch (release via the normal build).
- Findings: reference/BODY_MODULE_FIELD_FINDINGS.md, reference/BCM_CONFIG_BYTE_MAP.md.

## Key technical facts
- Engine output control works end to end: `30 <id> 07 <mask> <state> 00 00`, release `30 <id> 00`, ECU 7E0.
  MI lamp id 06 (tested OK). Injector disable id **0B**, masks #1=80 #2=40 #3=20 #4=10 — returns `7F 30 22`
  (conditions not correct) with engine OFF; needs the **engine running** (cylinder power-balance test).
- BCM/IPC writes (`3B`) sit behind one security level `27 01/02` (random 16-bit seed, lock-out after 2 wrong
  keys). No key, none published → body/cluster **coding is blocked**. The cluster oil-service reset is behind
  the SAME gate, so likely blocked too.
- Clutch/brake signals: **brake switch confirmed** (`engine.can.00.brake_switch_p133b1`; parking brake
  `bcm.can.08...p48b1`). **Clutch switch confirmed 6 Dec 2026** (probe `pedals`): `engine.can.00` byte133 bit5 (pressed) and bit7 (sets 0.3-0.6 s
  later, "fully in"?). Handbrake: `bcm.can.08.parking_brake_switch_p48b1`, bit SET = handbrake on (0x1A), clear = down (0x18). Catalogue labels still say
  Unconfirmed until updated deliberately.

## Feature decisions (all AA-screen unless noted)
1. **Expandable action button** — a dot that fans out to Connect / Record / Clear Codes (state-aware).
   Replaces the single multi-function control. Backbone for the rest.
2. **Output functions screen** — state-gated list of engine outputs (greyed unless car state allows, e.g.
   injector-cut needs engine running), reply code shown. OPEN: Paul earlier said outputs could live in the
   diagnostics tab (rarely used); latest word is AA-screen. Decide placement when building — default: reachable
   from the AA expandable button, full list in diagnostics.
3. **Clear codes / fuel-trim reset** — service 04 clear-DTC (resets trims/readiness as a side effect).
   Available in diagnostics AND one-tap on AA via the expandable button.
4. **Info text row above the dials** — replicate the existing dial-row section as a text-only row; hide it
   when empty. Start with 2-3 learned values (fuel trim %, idle learn).
5. **Launch / rev-hold (experimental)** — needs clutch switch confirmed. Use clutch+brake+throttle+RPM with
   injector-disable and/or a rev-limit output. Prototype read-only (detect the gesture) before any actuation;
   OBD timing is coarse and fuel-cut stresses the drivetrain.

## OBD capability ideas (after Paul's review)
- **Boost/wastegate** — NOT a separate feature (Paul's call). Both fields exist but ship DISABLED:
  `engine.can.00.boost_pressure_p147` (result) and `engine.can.00.wastegate_valve_p47` (ECM command). The
  shipped catalogue is all-disabled by design (FieldCatalogLoaderTest enforces it; user enables fields via the
  Config screen). So: enable these two from the Config screen at runtime, NOT in the JSON. Review together in
  History; optionally a history overlay later.
- **EVAP purge/vent logging to identify the after-drive "pumping" noise** — KEEP (read-only, no test command).
  Log `engine.can.00.evap_canister_purge_value_p45`, `engine.can.00.evap_vent_valve_p125b6`, and the EVAP
  purge-flow duty while the noise occurs; if active, that's the EVAP system cycling. Investigative, not a gauge.
- **Service-light (oil reminder) reset** — UNTESTED/UNKNOWN. The cluster answers `27 01` (has a security level)
  but we have NOT established whether the oil-reset path needs it. Do a read-only check + cautious probe of the
  reset before promising it either way. (Earlier notes claiming it is/ isn't gated were both unverified.)

### Possible / someday list (no action now)
- **Freeze-frame + per-cylinder misfire** — only useful once there's a hard fault to capture; none right now.
- **EVAP leak test (service 31)** — active leak test; only if chasing an EVAP code. Separate from the read-only
  EVAP noise investigation above.
- DPF test — N/A (petrol K14C). DROPPED.
- "What changed" snapshot — a normal export covers it; no dealer visits. DROPPED.

## Order of operations
1. Expandable action button on the AA screen (Connect / Record / Clear Codes).
2. Clear-codes / fuel-trim reset action (wired into #1 and diagnostics).
3. Output functions screen (state-gated engine outputs).
4. Info text row above the dials (hide when empty).
5. Next car session (battery charged): confirm clutch switch; run injector power-balance
   (see [[suzukiscope-live-injector-cut-todo]]).
6. Enable boost_pressure_p147 + wastegate_valve_p47 fields (review in History; no standalone feature).
7. EVAP purge/vent logging to catch the after-drive pumping noise (read-only).
8. Service-light reset via the probe — discover the reset command, then test on the car when battery healthy.
(Possible/someday: freeze-frame + per-cylinder once a hard fault exists; EVAP active leak test if needed.)
