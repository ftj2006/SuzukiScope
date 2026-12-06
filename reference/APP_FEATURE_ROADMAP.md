# SuzukiScope app roadmap

Started as a handoff on 2026-12-05; refreshed 2026-12-06. The app has three tabs: **Dashboard**
(ui/DashboardScreen.kt), **Configure fields** (ui/ConfigScreen.kt) and **Diagnostics** (ui/DtcScreen.kt,
with Output tests in ui/OutputControlsScreen.kt). Connect lives in ui/ConnectionBar.kt. Android Auto is
androidApp/.../auto. The probe CLI is in tools/probe. Current state and pending car runs are in
[HANDOVER.md](../HANDOVER.md).

## Key technical facts
- Engine output control works end to end: `30 <id> 07 <mask> <state> 00 00`, release `30 <id> 00`, ECU 7E0.
  MI lamp id 06. Injector disable id **0B**, masks #1=80 #2=40 #3=20 #4=10: refused (`7F 30 22`) until the
  engine is **warm** (accepted at 82 °C coolant, refused up to 64 °C); revs and sessions don't matter.
  All four cuts accepted; laptop power balance gave dips of 115/114/129/128 rpm (balanced).
- BCM/IPC writes (`3B`) sit behind one security level `27 01/02` (random 16-bit seed, lock-out after 2 wrong
  keys). No key, none published, so body/cluster **coding is blocked**; the IPC has no path to the service
  reminder (only sessions F1/F2, `3B` refused in both).
- Pedal and brake switches (engine `21 00` byte 133): brake bit 1; clutch bit 5 (pressed) and bit 7 (sets
  0.3–0.6 s later); labels are confirmed in the catalogue, but which clutch bit is which contact is open.
  Handbrake: `bcm.can.08.parking_brake_switch_p48b1`, bit set = on.

## Feature decisions and status
1. **Action button on Android Auto** — DONE as a single "…" button opening an Actions screen (Connect,
   Record, Clear codes); the host allows only two floating buttons.
2. **Output functions screen** — DONE: Diagnostics → Engine → Output tests, grouped, with live RPM/coolant,
   engine-running and warm-engine gates, and a power-balance test.
3. **Clear codes** — DONE: engine clear (Suzuki 14, then UDS, then OBD 04) from Diagnostics and the AA Actions
   screen; per-module clear (`14 FF 00`) from Diagnostics. First non-engine clear on the car still to do.
4. **Info text row** — DONE as Text rows on Android Auto and text chips on the phone (they colour at the
   field's limits).
5. **Launch / rev-hold (experimental)** — OPEN. Needs the clutch bits settled and `probe cutrev` (does a cut
   hold under throttle?). Prototype read-only (detect the gesture) before any actuation; fuel cut stresses the
   drivetrain.
6. **Recording viewer** (summary per field, then a time graph) — parked by Paul (6 Dec).
7. **Freeze frame** — research: unknown whether this ECU supports it; needs a probe run.

## Other ideas (after Paul's review)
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

- **In-app feedback → GitHub Issues** — DEFERRED until the wider tester rollout and the repo split (the main repo
  is public). Design agreed: in-app form → Cloudflare Worker → issue in a private feedback repo. See HANDOVER.md
  "Later, before a wider tester rollout".

### Possible / someday list (no action now)
- **Freeze-frame + per-cylinder misfire** — only useful once there's a hard fault to capture; none right now.
- **EVAP leak test (service 31)** — active leak test; only if chasing an EVAP code. Separate from the read-only
  EVAP noise investigation above.
- DPF test — N/A (petrol K14C). DROPPED.
- "What changed" snapshot — a normal export covers it; no dealer visits. DROPPED.

## Order of operations
1. Car runs at warm idle: `probe cutrev`, then `probe outputs`; settle the injector warm threshold.
2. Check 1.6.45 (and Parked gauges, once released) on the phone and car: Config drag/fold/park, Diagnostics scan and per-module clear (BCM first),
   power balance.
3. Launch / rev-hold read-only prototype once the clutch bits and `cutrev` are known.
4. EVAP purge/vent logging to catch the after-drive pumping noise (read-only).
(Possible/someday: freeze-frame + per-cylinder once a hard fault exists; EVAP active leak test if needed.)
