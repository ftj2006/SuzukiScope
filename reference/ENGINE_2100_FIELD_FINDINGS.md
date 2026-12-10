# `21 00` field findings tracker (engine 0x7E0, ABS 0x261)

Running record of what each undecoded or doubtful byte does on this car (ZC33S, MED17, ECU 33980-68R0), with the evidence.
Offsets exclude the `61 00` header (catalogue `skipBytes` = offset + 2). Update this file whenever new data changes a verdict.

Status: **Confirmed** (two independent checks agree) · **Likely** (one strong check) · **Candidate** (pattern fits, needs a test)
· **Unsupported** (constant `FF`/`00` on this car).

Last reviewed: 2026-12-02 with the 2026-11-21 weekend logs, same-car captures through 1 Dec, and a separate 18:30 automatic-
car scan (ECU 33980-68R1). The 21 Nov track sessions were on booster; the user reports less booster in the tank before
24/27 Nov and none on 1 Dec. The user reports ESP is disabled on track by triggering a brake-pedal-switch fault; TC is a
separate setting that can be compared. This is not an official ESP toggle. Keep that fault state fixed during TC comparisons
and do not infer ESP causation from coincident ABS status bits alone.

## Engine `21 00` (0x7E0)

### Undecoded bytes

| Offset | Status | Best reading | Evidence | Next test |
|---|---|---|---|---|
| 15 | **Likely** | Fuel system status, OBD PID 03 coding: 1 = open loop (not ready), 2 = closed loop, 4 = open loop for driving conditions | Values only 1/2/4. With 2, the upstream O2 voltage (74) switches 0.15–0.80 V and offset 17 moves (84% non-zero). With 4, O2 sits near 0.94–0.95 V at WOT or 0.07 V in fuel cut and offset 17 is frozen at 0. Across the new runs, 04 predominates in driving/open-loop operation and 02 at idle/closed-loop. Value 1 appears just after a restart. | Cold start log: expect 1 until warm. Check whether the open-loop RPM threshold moves with coolant or charge-air temperature. |
| 48 | **Likely** | Intake VVT position (target or actual), scale unknown | New logs extend its observed range to 0–161. Earlier data: 0 at idle and in fuel cut; 115–155 at part load from 1,000 RPM; at full pedal it falls with RPM (≈100 at 3,000 → 30 at 5,800). Its rate of change correlates with the VVT-in target−actual byte 49 (r = −0.47, 21k samples). Exhaust VVT bytes 51–53 are `FF` (unsupported). | Compare with an SZ Viewer screen or a scan tool showing intake cam angle; then fix the scale (0.353°/bit would give ≈ 55° at 155). |
| 0–7, 9–14, 16, 25–26, 32–33, 51, 53–57, 68–73, 76–81, 84–96, 106, 108–110, 112–114, 116–117, 119, 121–122, 127–131, 135, 141–143, 146, 148–207 | **Unsupported** | — | Constant over every sample. | Recheck if a future log shows variation. |

Catalogued fields that are constant `FF` on this car (not supported): 19, 20, 22 (Bank 2 channels), 46 (EGR), 50 (IMRC),
52 (VVT exhaust diff), 66–67 (throttle motor power), 82–83 (A/F sensor), 101 (fuel level), 102 (refrigerant pressure),
104–105 (generator duties), 118 (brake booster pressure), 123, 125, 138, 139, 140. Offset 115 is constant `1F`.

### Catalogued fields whose meaning is now clearer

| Offset | Catalogue label | Finding | Status |
|---|---|---|---|
| 17 | Short-term fuel trim | Behaves like a short-term fuel trim: moves −4.7…+1.6% around 0 in closed loop, held at exactly 0 in open loop (offset 15 = 4). MotorData labels it short-term fuel trim. | Likely |
| 18 | Long-term fuel trim | Slow value consistent with adaptation; MotorData labels it long-term fuel trim. Independent OBD PID 07 comparison remains outstanding. | Likely |
| 21 | Total fuel trim | MotorData labels it total fuel trim. In closed loop with byte 17 non-zero, it is within one encoded step (0.78125%) of bytes 17 + 18 in 866/887 samples on the 1 Dec 15:42 manual run and 4,126/4,242 on the 18:43 automatic run. | Likely |
| 147 | Boost pressure (absolute) | Pressure upstream of the throttle (charge pressure): equals MAP at full throttle, stays high when the throttle closes. | Confirmed |
| 38–39 | Air flow (0.01 g/s) | 1.55–1.63 g/s at idle, 99–120 g/s at full pedal 3,000–5,500 RPM; usable as the power proxy. | Likely |
| 47 | Wastegate valve | 90–98% while spooling, 55–65% holding boost, ≤ 35% when the ECU does not want boost (torque interventions, lift-off). Higher = more closed. | Likely |
| 27 | Advance angle | At the same boost and RPM, 5.0° median at full pedal but −1.5° at 75–88% pedal: spark is used for torque control, so only full-pedal values show knock. | Confirmed |

### Status bits

| Offset.bit | Catalogue label | Finding | Status |
|---|---|---|---|
| 124.1, 124.2 | A/C fan, (unlabelled) | Both switch on together with coolant ≥ 102 °C (100% at 104–106 °C); likely radiator fan medium/high stages rather than A/C. | Likely |
| 126.2 | (unlabelled) | Set on 58% of pedal lifts from boost (charge pressure ≥ 150 kPa), 4% otherwise; median charge pressure 109 kPa when set. The 24 Nov, 27 Nov and 1 Dec logs retain the separation: about 29–60% of boost-lift samples versus 1–4% otherwise. Candidate: turbo recirculation (bypass) valve; no direct actuator or sound check yet. | Candidate |
| 133.4 | (unlabelled) | Follows the brake switch (133.1) 99% of the time: second brake switch (stop-lamp/brake pedal pair). | Likely |
| 133.5, 133.7 | (unlabelled) | While moving, set samples have no matching gear (clutch slipping or disengaged) 32% / 49% of the time, against 1–2% when clear. Candidate: clutch pedal switches. | Candidate |
| 134.0, 134.1 | (unlabelled) | Only at 130–148 km/h with the pedal ≤ 53% and the throttle open: cruise control engaged. | Likely |
| 136.1 | Idle (CTP) switch | Set at pedal 0. | Confirmed |

## ABS `21 00` (0x261, 52 bytes)

Follow-up coverage: 24 Nov 06:44 recorded 11 TCS-engine-bit samples and no stability/TCS-brake-bit samples; the 24 Nov
afternoon file had one TCS-engine-bit sample. No such bits were seen on 27 Nov. The 1 Dec recording has no ABS file, so
there is no intervention context for its lower-airflow fifth-gear samples. These are status-bit observations, not proof
that TCS acted or that ESP was enabled.

| Offset | Status | Reading | Evidence |
|---|---|---|---|
| 7, 8, 9, 10 | **Likely** | Wheel speeds, 1 km/h per bit | Median difference to engine speed 0. Under full pedal in 1st–3rd, 7 and 8 read ≈ 1.8 km/h above 9 and 10 (driven fronts slipping); equal under braking. Offset 10 is the slowest in left-hand corners. Exact wheel order unconfirmed. |
| 17 | **Confirmed** (zero and direction) | Master cylinder (brake) pressure; MPa = raw × 0.1 − 2.0 is the catalogue scale, not checked against a gauge | 2026-12-08, 9,114 replies paired with engine data: exactly 0 MPa with the brake off and moving, rises with braking (r = 0.78 with deceleration), up to about 8 MPa. |
| 18 | Catalogue | Lateral acceleration (×0.02 − 2.56 g) | Reaches −0.86 g in left-hand corners. |
| 19–20 | Catalogue | Yaw rate (×0.05 − 1638.4 °/s) | −39 °/s in the same corners; sign matches lateral g. |
| 41.1 | **Candidate** | Stability-control status | Set in short windows that coincide with most full-pedal cuts on 21 Nov 08:50–08:53 at 0.6–0.85 g. User reports ESP disabled via a brake-pedal-switch fault; this bit's action/state semantics need validation. |
| 41.2 | Catalogue | TCS (brake) | Never set in the weekend logs. |
| 41.3 | **Candidate** | TCS (engine) status/request | Short windows near 41.1 and the same engine cuts; compare TC on/off with ESP fault state held constant. |
| 42.3 | **Likely** | ESP OFF switch input (momentary) | Set only during button presses; it does not latch and is not the mechanism the user reports using to disable ESP. |

## Separate automatic-car scan (2026-12-01 18:30+)

Do not merge these results with the primary car's power reference. The snapshot identifies a separate ZC33S MED17 ECU,
supplier 33980-68R1. The 18:31 connection log contains 419 `21 00` replies over about 2.5 minutes, all stationary: speed
0 km/h, about 799 RPM, pedal 0%, and MAP 27–29 kPa. This is useful for idle/static field checks, not automatic gear or
road-load validation. The 16:40 connection log is kept separate per the user's timing correction.

Additional same-car runs were supplied for 17:28, 17:56, 18:18 and 18:43. The first three CSVs contain only oil/water
temperature, absolute boost, RPM, actual throttle and speed; they do not contain accelerator pedal, target throttle, MAF,
or TCM fields. The 17:28 CSV has one moving actual-throttle-open burst (15–44 km/h, 2,109–2,984 RPM); the 17:56 CSV has
several moving bursts, including 106–122 km/h at 2,326–2,688 RPM and absolute MAP up to 1.81 bar. The 18:18 CSV is mostly
stationary/low-speed. These CSVs alone cannot distinguish ECU throttle intervention from driver pedal movement.

The 18:43 raw file contains 12,016 engine `7E0 21 00` samples over about 45 minutes, but no `7E1` TCM or ABS replies. It
contains one clear high-demand interval around 67–99 km/h: pedal stays at 100% while target and actual throttle close to
about 48–54% for four samples, then reopen. At the same time RPM falls from about 5,830 to 4,214 as speed rises from 76 to
79 km/h; the RPM/speed ratio steps down from about 77 to 53. This is consistent with an automatic upshift and its brief
torque-management throttle closure. There is no fuel-cut flag. Without a TCM gear signal or ABS context, this short event
cannot be attributed more specifically, but it does not look like a sustained power reduction.

Suzuki's [official 2017 ZC33S specification sheet](https://www.suzuki.co.jp/suzuki_digital_library/pdf/1_auto/swiftsports/162.pdf)
lists 6AT ratios 4.044, 2.370, 1.555, 1.159, 0.851 and 0.672, with final reduction 3.683. Suzuki's [Swift Sport
specification](https://media.suzuki.co.uk/assets/documents/original/3810-SuzukiSwift+SportMajor+specifications.pdf) lists
195/45R17 tyres. Using their nominal diameter/circumference gives theoretical RPM/speed plateaus of about 130, 76, 50, 37,
27 and 22 RPM per km/h. The 18:43 moving capture's observed clusters around 127, 78–79, 50–52, 37–39, 27–29 and 21–23
closely match the six 6AT ratios. The user reports this car has slightly larger wheels than standard. If that means larger
overall tyre rolling circumference, it should lower RPM/speed ratios; however, most observed clusters are about 2–3% above
the nominal-tyre calculation. Do not attribute this offset to the larger wheels alone. The exact tyre size and rolling
circumference, ECU speed scaling/rounding and converter lock-up state need checking before setting narrow ratio thresholds.
The ordered ratio pattern is specification-backed; the per-car RPM/speed thresholds remain provisional.

These are still inferred gear states, not direct TCM gear readings: converter slip and shifts can move a sample outside a
ratio band. The current estimator uses the primary car's manual ratios; it reports unknown gear for 5,107 of 9,339 moving
samples and can assign some automatic ratios to misleading manual gear numbers. Keep the profile explicitly selectable or
TCM-detected, and apply a short stability/hysteresis check around shifts. The selector-position fields from `7E1 21 05`
indicate P/R/N/D, not the internal 1–6 gear; their voltages still need to be recorded while changing selector positions.

The ECU `7E0` table probe returned 25 tables and explicit negative responses for 231 other IDs (no silent timeouts):
`21 00`, `27`, `28`, `30`–`36`, `3A`, `3C`, `3D`, `40`–`49`, `A2`, and `D0`. The shipped catalog has field mappings
for this engine's `21 00`, but not for most of these additional tables; a positive reply alone does not establish a field
meaning or scaling. `21 D0` contains an ECU identification string for a Bosch MEDC17 application. The snapshot also contains
stored records for P0113, P0A5A and P1610; these are stored codes, not proof they were active during the idle capture.

The full-catalog field test separately queried the transmission controller at `7E1`. `21 05` returned a valid table; the
existing catalog decodes bytes 9–10 and 11–12 as **Selector Position Sensor #1/#2**, yielding about 0.650 V and 4.335 V in
the single captured sample. This confirms the table responds and the fields decode, but not which selector positions those
voltages represent: no P/R/N/D changes were captured. Search Config for `Selector Position Sensor` after loading the full
catalog, then record the readings with the vehicle safely stationary, brake held, and each selector position selected.

The same TCM test got negative responses for `21 00`, `21 01`, `21 03`, `21 04`, `21 06` (NRC `12`) and `22 10 01`
(NRC `11`). The broad `21 00`–`21 FF` table probe was addressed only to engine ECU `7E0`, not TCM `7E1`. Therefore the
existing `engine.gear` estimate, which uses the primary car's manual gear ratios, is not validated for this automatic car;
this stationary capture cannot be used to infer its actual gear or ratio. (Superseded 2026-12-07: engine `21 00` byte 108
carries the TCM's own gear; see "Automatic-car drive" below.)

P0113 is catalogued as intake-air-temperature sensor circuit high. The `21 00` channel labelled Intake Temp decoded around
−22 to −21 °C at stationary idle, which is suspect in this context and consistent with investigating the stored P0113.
Do not use this vehicle's intake-temperature field for density correction until the sensor reading and ECU-specific scale
are checked. Other mapped values (including rail pressure and load) remain catalog-labelled readings, not independently
validated for the 68R1 calibration.

## Automatic-car drive (2026-12-07 08:11)

Source: Google Drive `SuzukiScope/pj-suzukiscope-run-20261207-081113.csv` and the matching `-raw-` file. A 10.3-minute
drive polling engine `21 00`, ABS `21 00` and BCM `21 08` (one engine reply every ~1.1 s; 564 replies). No VIN in the
files, so it isn't confirmed to be the same automatic car as 1 Dec. Its intake-air temperature read a plausible 16–27 °C,
unlike the −22 °C seen on 1 Dec. Compared against the primary (manual) car's 2026-12-04 raw capture (748 engine replies).

**Conditions and values.**
- Baro 83–84 kPa (about 1,600 m). Outside 16–17 °C.
- Oil went from 43 to 89 °C and coolant from 54 to 95 °C over the drive.
- Peak boost 1.14 bar relative (MAP 198 kPa) at ~3,900 rpm in 4th, easing to 1.08 bar by 4,300 rpm.
- Peak MAF 102.5 g/s at 5,545 rpm in 2nd. A rough ×1.3 rule of thumb gives about 130–135 hp at the crank (estimated, unconfirmed).
- Peak longitudinal acceleration 0.40 g, after a kickdown to 2nd at 48 km/h.
- 11 stretches had the throttle plate at 70% or more.
- **Most pulls shift at only 3,100–3,800 rpm with the plate at 99.6%**, so plate position alone doesn't mean full pedal on this
  engine. The accelerator pedal wasn't recorded, so add it (and target throttle) to any future pull analysis.
- The kickdown went 48 → 101 km/h in about 5 s, with the 2→3 shift at 5,545 rpm.
- At that shift the plate briefly closed to 51% ("throttle cut vs pedal" 49%, the drive's only cut). That's shift torque
  management, as on 1 Dec, not a sustained power reduction.
- Long-term fuel trim was −9 to −16% only at idle and on the overrun (MAF ~2 g/s) and +1 to +4% at cruise. That's often
  evaporative purge at idle; not a fault on its own.

**Gear ratios.** RPM per km/h clusters at 22, 28, 38, 51 and 78–81 (6th to 2nd), matching the 6AT table already in
`engine.gear`. 1st spreads from 100 to 180+ (converter slip at launch). 6th is used from ~58 km/h at 1,300–1,750 rpm.
The ratio stays on its plateau on the overrun, so the converter is locked when coasting. The app's ratio estimate gave
gear 0 for 56 of 413 moving samples; byte 108 below replaces it on automatics.

### Automatic-specific bytes (tracker)

Bytes that behave differently on the automatic, or exist only on it. Add new ones here as more automatic logs arrive.
Status follows the rest of this file: **Confirmed** (used by the app), **Likely**, **Candidate**, **Unknown**.

| Where | Manual car | Automatic car | Meaning | Status |
|---|---|---|---|---|
| Engine `21 00` byte 108 | always `FF` | 0–6, 8, 9 | Gear reported by the TCM: 1–6 engaged (1 also standing in D), 0 changing gear or neutral, 8 reverse, 9 park. Matched the RPM/speed gear in 57/57 (2nd), 129/131 (3rd), 76/76 (4th), 51/51 (5th), 8/8 (6th). The end of the drive reads D → 0 → R → 0 → D → P. | **Confirmed** for 1–6 and 0 (used as `engine.gear` since this drive). 8 = R confirmed; 9 = P **or N** (lever check, 17:28 below). |
| Engine `21 00` byte 122 | always 144 | 122–150 | About 150 on the overrun, 122–127 under load, 133–135 stopped in D; fixed at 145 for the first ~2.5 cold minutes. Gearbox torque or lock-up related? | **Unknown** |
| Engine `21 00` byte 113 | 66 | 58 | Constant per car; calibration or variant code. | **Candidate** |
| Engine `21 00` byte 123 | 19 | 17 | Constant per car; calibration or variant code. | **Candidate** |
| BCM `21 08` offset 47 | – | `44` only in P (8/8), else 0 | Selector in Park (shift-lock / key interlock input?). | **Candidate** |
| BCM `21 08` offset 50 | – | 2 in P (6/8), else 0 | Selector in Park, second signal. | **Candidate** |
| TCM `7E1 21 05` bytes 9–10, 11–12 | no TCM | 0.650 V / 4.335 V (1 Dec, one sample) | Selector position sensors #1/#2 (catalogue). | **Catalogue**: voltages per P/R/N/D still to record |

The other differences between the two cars' `21 00` tables are none: every other byte varies (or stays fixed) the same way on
both. On the **manual** car, byte 139 read 1 (else 3) only during one steady 42–52 km/h stretch in 4th: possibly cruise
control or the speed limiter. Candidate, unchecked.

**Still unknown:** gearbox oil temperature, lock-up state, shift-solenoid and line-pressure data. These would be in the TCM's
own tables. Only `7E1 21 05` has been read so far (`21 00`, `01`, `03`, `04`, `06` were refused); a full `21 00`–`21 FF`
sweep of `7E1` hasn't been done. See HANDOVER.md, "Automatic gearbox module read".

## Automatic-car lever check and drive (2026-12-07 17:28)

The owner moved the lever P, R, N, D, N, R, P while stationary, then drove, using manual mode near the end. The raw file
has 780 `7E1 21 05` replies (about 0.7 Hz) beside engine `21 00`. Offsets below count from the start of the reply.

| Where | Reading | Status |
|---|---|---|
| Engine byte 108, TCM byte 84 | 9 in **both P and N**, 8 reverse, 1-6 gear, 0 changing/engaging. 9 is not "park" alone. | **Confirmed** |
| TCM byte 83 | Lever: 8 = R, 9 = N, 10 = P, 11 = D, 14 = manual (14 also appears in D for some samples). | **Confirmed**. 14 with the D voltages is temporary manual mode (8 Dec) |
| TCM bytes 9-10 / 11-12 (selector sensors, V) | P 0.66/4.33, R 1.66/3.33, N 2.16/2.83, D 2.66/2.33, M 3.18/1.81 | **Confirmed** |
| TCM bytes 2-3 / 4-5 (input / output shaft, rpm x 0.25) | Median ratios 4.046, 2.372, 1.555, 1.159, 0.852, 0.673 for gears 1-6 | **Confirmed** |
| TCM byte 127 bit 5 / bit 4 | Reverse lamp (R only) / start permitted (P and N) | **Confirmed** |
| TCM byte 109 "vehicle speed (Engine CM)" | Always 255 on this car | Not usable |
| TCM byte 116 paddles | Bit 4 up, bit 5 down, as in the catalogue (8 Dec: each held in P; downshifts in D) | **Confirmed** |

**Bytes SZ Viewer does not map** (same recording):

| TCM bytes | Reading | Status |
|---|---|---|
| 6 | Gearbox oil temperature, °C = raw - 40. Rose smoothly 32 to 84 °C in 18 minutes, lagging coolant (50 to 92 °C). | **Confirmed** (see 8 Dec start below) |
| 59 | Coolant temperature, °C = raw - 40 (within 2 °C of the engine's value in 767 of 780 samples) | **Confirmed** |
| 50-51 | Engine speed, rpm = raw x 0.25 | **Confirmed** |
| 106 | Vehicle speed, km/h | **Likely** |
| 55-56, 57-58, 102-103 | Torque signals: about 790 at idle, 715 on the overrun, 1600 at full pedal. Nm = raw / 4 - 200 fits | **(estimated)** scale |

Lock-up: with TCC solenoid current (bytes 29-30) of 500 mA or more, engine speed minus input shaft speed has a median of
0 to 5 rpm in gears 2-6, so slip and lock-up state can be shown.

Full pedal in manual mode was only seen between about 4,300 and 5,760 rpm, so the forced-downshift point was not tested.
The 2-3 upshift followed 5,760 rpm; the log can't show whether the driver or the gearbox asked for it.

Gearbox snapshot: only tables `05`, `30`, `31`, `32`, `60`, `61`, `7F`, `80` answered. `1A 8A` reads `3E120-68R7`,
programming date 2019-09-02; `21 80` is the text `89503FK00G2` (meaning unconfirmed). `30`-`32` hold
repeating 34-byte records that look like samples around a stored event (rpm-like pairs, a temperature-like first byte);
`60`-`61` look like 32-bit lifetime counters. Both **unconfirmed**: compare with a second snapshot after more driving.

## Automatic-car start and drive (2026-12-08 08:07)

12 minutes, 528 `7E1 21 05` replies.

- **Gearbox oil temperature (byte 6):** started at 24 °C with outside 20, intake 19, engine oil 30 and coolant 41 °C, and
  rose smoothly to 71 °C while coolant reached 90. A separate, slower temperature that starts near ambient.
- **Paddles (byte 116):** held in P, bit 5 (down) then bit 4 (up). In D, three of the five entries into lever value 14
  follow a bit 5 sample with the gear going 5 to 3; the other D entries most likely fell between samples. The selector
  sensors stayed at the D voltage (2.66 V), against 3.18 V with the lever really in manual.
- Gear ratios, coolant byte 59 (526/528 within 2 °C) and lock-up slip repeat the 7 Dec figures.
- The app showed P and N correctly, with a brief "P/N" on a few readings, mostly while the lever was moving.

## Automatic car, 8 and 9 Dec drives and second gearbox snapshot (2026-12-10)

Two drives (21 min on 8 Dec, 12 min on 9 Dec; about 15 km, 2,000 `7E1 21 05` replies) and a gearbox snapshot taken 9 Dec.

**Solenoid currents (`7E1 21 05`, catalogue offsets) by gear (byte 84), medians in mA.** The same in both drives.

| Gear | Line P | A | B | C | D | TCC |
|---|---|---|---|---|---|---|
| P / R / N | 922 | 100 | 100 | 100 | 343 (R and N 416) | 100 |
| 1 | 990 | 420 | 100 | 100 | 343 | 100 |
| 2 | 990 | 435 | 100 | 457 | 283 | 453 |
| 3 | 984 | 435 | 100 | 100 | 419 | 471 |
| 4 | 991 | 433 | 720 | 100 | 281 | 475 |
| 5 | 992 | 303 | 720 | 100 | 419 | 473 |
| 6 | 966 | 304 | 718 | 455 | 190-283 | 473 |

Line pressure drops to about 740 mA while shifting (gear byte 0). The monitor currents (bytes 34-45) match the control
currents to within a few mA. Byte 33 (oil pump duty) is 255 (127.5 %) throughout. The TCC current is about 450-475 mA in
gears 2-6 and 100 mA in P, R, N and 1st, so it shows when the converter is commanded to lock.

**Unmapped bytes:**

| TCM byte | Reading | Status |
|---|---|---|
| 7 | Battery voltage, about raw x 0.257 V. Tracks engine bytes 99-100 (r = 0.99) but reads 0.3 V lower | **(estimated)** scale |
| 69 | Follows the output shaft (bytes 4-5) and speed byte 106 (r = 0.996) | Likely vehicle speed again |
| 54 | Low (11-20) at idle and closed throttle, large when the pedal is down; follows engine byte 62 (r = 0.97) | **Unknown** |
| 96 | 119 until warm, then 120 | **Unknown** |

**Second gearbox snapshot** (about 65 minutes of engine running after the first, 27 km of it recorded):
tables `30`-`32` are byte for byte unchanged, so they are stored data, not live values; `80` and the `1A` identifiers are unchanged.
Tables `60` and `61` changed: every 24-bit counter rose by 58,000-70,000 (a few by 5,000-15,000 or 130,000, one by 455,000), which at
about 16 ticks a second fits the running time, and the 16-bit counters rose, some wrapping. **Unconfirmed**: units and
meaning of each counter. `7F` bytes 2-5 fell 1.4 % and 9 % between the snapshots.

**Learned power reference:** air flow, boost and timing cells exist only up to 4,500 rpm, 1-3 samples each, at 83-84 kPa
ambient. Full-pedal logs reach 5,865 rpm and about 103-104 g/s at 5,500-5,700 rpm. Learning needs MAP of 180 kPa or more
(`MIN_BOOST_KPA`) and this car's boost tapers below that at altitude above about 5,000 rpm, so the threshold is probably what
stops the top end being learned. Both cars run at the same altitude; this one is simply tuned for less boost. Changed
2026-12-10: learning no longer needs a fixed pressure. It needs boost settled (three replies rising under 8 kPa) and at
least 50 kPa above ambient (`MIN_BOOST_ABOVE_BARO_KPA`), so each tune is learned at its own boost.

**Mapped as fields (all off by default; Configure → search "gearbox"):** `at.gear` (byte 84), `at.coolant_temp` (59),
`at.engine_rpm` (50-51), `at.battery_voltage` (7, estimated scale), `at.vehicle_speed` (106, Unconfirmed). Catalogue
paddle up/down, start lock and reverse lamp bits are now marked verified; the TCC current field is searchable as lock-up.

## Not found yet

- A latched "ESP off" state: not in ABS 42.3. The user's brake-switch-fault method is separate from the momentary switch input; the persistent fault/state is not identified in these logs.
- An engine-side torque-intervention reason: no engine bit identifies whether a throttle/boost reduction came from TC,
  another engine limit, or the user's ESP-disabled-by-fault state. Detection currently has to use throttle, wastegate and MAP.
- A knock-retard or knock-count byte in `21 00`: still none (see KNOCK_BASELINE_NOTES.md). Candidate stores: `21 32/33/36/3D`.
- No additional undocumented variable offsets beyond bytes 15 and 48 were found in the new logs. The catalogued A/F sensor
    bytes 82–83 remain `FF FF` in all four captures, so the mixture/lambda estimate cannot be independently checked from
    these recordings. Upstream O2 remains a narrowband voltage channel (typically 0.94–0.95 V at WOT), not a substitute for
    measured wideband lambda.

## Searchable app candidates added

The Config catalogue now includes disabled-by-default candidates labelled **Unconfirmed**. Search aliases are matched in
the Config field filter but do not clutter gauge labels. The raw byte/bit is preserved, so an incorrect interpretation can
be corrected without changing the underlying reading:

- Engine byte 15 fuel-system state; byte 48 raw intake-cam/VVT position.
- Bank 1 channels A/B/C with possible short-term/long-term fuel-trim aliases.
- Fan-stage bits 124.1/2; turbo bypass candidate 126.2.
- Second brake switch 133.4; clutch-switch candidates 133.5/7; cruise-state candidate 134.0–1.
- ABS wheel-speed candidates at bytes 7–10, deliberately named A–D until cornering/slip evidence identifies wheel positions.
- Confirmed-useful search aliases for airflow, charge pressure, wastegate, stability and TCS signals.

Unconfirmed means the pattern is consistent with the named function on the sampled car, not that the ECU definition or
scaling has been independently verified. Search by `unconfirmed`, `STFT`, `LTFT`, `VVT`, `fan`, `clutch`, `cruise`,
`wheel speed`, `turbo bypass`, `charge pressure`, `ESP`, or `power reduction`.
