# Knock / timing baseline notes (ZC33S, MED17, ECU 33980-68R0)

Started 2026-11-17 from the 40-minute drive in `pj-suzukiscope-connection-log-20261117-160038.txt`
(8,755 engine `21 00` replies, about 5 per second). Tooling: `reference/analyse_knock_baseline.py`,
baseline output: `reference/knock-baseline.json`.

> **2026-11-23 update:** the weekend logs showed that the ECU also uses spark for normal torque control: at the same boost
> and RPM, advance is about 6° lower at 75–88% pedal than at full pedal. Timing below the baseline only indicates knock
> with the pedal held at ≥ 95%; `under_load()` (pedal ≥ 60%) is too loose. Power-limit analysis, ESP findings and the
> newer detector: [POWER_LIMIT_ANALYSIS.md](POWER_LIMIT_ANALYSIS.md), `reference/analyse_power_limits.py`.
> Field meanings: [ENGINE_2100_FIELD_FINDINGS.md](ENGINE_2100_FIELD_FINDINGS.md).

## Gears (RPM per km/h)

| Gear | 1 | 2 | 3 | 4 | 5 | 6 |
|---|---|---|---|---|---|---|
| RPM ÷ km/h | ~127 | 72.5 | 53.8 | 40.8 | 32.3 | 28.0 |

Ratios between gears match the published 6MT ratios (3.615 / 2.047 / 1.518 / 1.156 / 0.918 / 0.794) within 1%.
A sample is in a gear when RPM ÷ km/h is within 6% of that gear, at 10 km/h or more and 900 RPM or more.

## `21 00` offsets used (offset excludes the `61 00` header)

| Offset | Field | Decoding |
|---|---|---|
| 27 | Ignition advance | raw × 0.5 − 64 ° |
| 28–29 / 30–31 | Fuel rail pressure / target | raw × 10 kPa |
| 34 | Calculated load | raw ÷ 2.55 % |
| 35–36 | RPM | raw × 0.25 |
| 40 | Speed | km/h |
| 41 / 44 / 147 | MAP / barometric / boost (absolute) | kPa |
| 42 / 43 / 145 | Coolant / intake (pre-intercooler) / charge air after the intercooler (B) | raw − 40 °C |
| 47 | Wastegate valve | raw ÷ 2.55 % |
| 63 / 64 / 65 | Pedal / throttle / target throttle | raw ÷ 2.55 % |
| 136 bit 0 | Fuel cut | flag |

## Baseline (first drive)

- Full throttle in 5th, 3,500–4,000 RPM: boost about 230 kPa absolute (baro 85 kPa), advance 3.5–5°, rail on its 21 MPa target.
- Intake air temperature (B) 30–40 °C on normal pulls; one low-speed pull reached 56 °C.
- Advance at full load rises with RPM (about 3° at 3,000 RPM, 6–7.5° at 4,000–4,500 RPM, 13–15° at 5,500–6,000 RPM).
- Lower gears run less timing at the same RPM and MAP, so the baseline is kept per gear.
- The baseline uses the best (highest) advance seen in each gear / 500 RPM / 20 kPa cell, because medians already include knock events.

## Findings

- No knock-retard or "limit active" byte in `21 00`: no undecoded byte that varies during the drive tracks the timing drops
  (varying undecoded offsets: 8, 18, 48, 97, 98, 103, 107, 120, 144; 48 falls steadily with RPM at full load and is not knock).
  Detection has to come from advance against the baseline.
- Engine ECU `0x7E0` refuses service `22` (`7F 22 11`, service not supported; `probe services`, 6 Dec 2026), so there are
  no identifier reads to scan. A bare `23` (read memory) gets `7F 23 12` rather than `11`; not investigated, and the
  addresses of any knock values are unknown.
- Likely knock retard at 1794924702786–703605 (16:02:25): 5th, 3,300–3,450 RPM, MAP 186–217 kPa,
  advance −2.5 to −5.5° where the same cell reaches 3–5°. Intake air temperature (B) normal (32–33 °C).
- Similar 6–8° drops at 1794924997337 (4th, 3,700 RPM) and 1794925604366 (5th, 3,590 RPM, adv −4.0 vs 5.0).
- Throttle intervention at about 1794926772250 (16:36:55): 2nd, full pedal, target throttle 44% while boost (200 kPa)
  overshot MAP (188 kPa): torque or overboost limiting. (2026-11-23: offset 147 is charge pressure before the throttle, so
  this is the throttle removing torque; ESP is the likely cause, as on 21 Nov, but there is no ABS data for this drive.)
- First comparison of the drive against its own baseline: long-term deficit +2.3° over 152 loaded samples;
  48 samples 3° or more below the best seen. A single drive is a weak baseline (232 loaded samples, many cells with only 3).

## Service manual (checked 2026-12-08)

- The K14C has one knock sensor, on the upper cylinder block on the intake side (under the intake manifold), read by the
  ECM on two signal wires. Faults are P0327 / P0328.
- Suzuki's scan tool data list for the K14C ECM has `Ignition Advance` but no knock, retard or octane item, so the
  dealer tool doesn't show knock either.

## Full byte scan (2026-12-08)

All of Paul's car's logs (74,136 engine `21 00` replies; other cars excluded): 2,384 held full-pedal boosted samples,
15 sharp retard events (12 of them on 21 Nov). Every byte, signed byte, 16-bit word and bit was tested two ways: against
the timing deficit within the same gear/RPM/boost cell and day, and for changing around the events more than in calm
full throttle.

- Only advance itself (byte 27) tracks the deficit (r = 1.00). The next best are RPM, speed and boost (r about 0.34),
  then bytes 48 and 144 (about 0.25), which drift with the pull and don't step at the event.
- Nothing behaves like a knock counter, flag or retard value. Treat `21 00` as not carrying one.

## Byte scan against power reduction (2026-12-08)

Same logs, offsets excluding `61 00`. Targets: air-flow and MAP shortfall at settled full pedal (1,896 samples, per
gear/250-RPM cell, air corrected for charge temperature), throttle-cut / boost-withheld samples (48), and values that sit
still within a drive but differ between drives (10 drives with enough full pedal).

- Everything that stood out is an already catalogued field: throttle sensor voltages (59, 60), rear O2 (75), fuel level
  (99), battery temperature (111) and the high-pressure fuel pump target (144, follows load). No limit flag, boost
  target or learned-retard value appears.
- Air shortfall per drive ranks with charge-air temperature (rank correlation 0.89) even after the density correction;
  the drives with the most timing deficit are not the ones most short of air. Only 10 drives, with road, fuel and
  weather mixed in, so this is a pointer rather than a cause.

## Long-term power loss (without octane booster) — hypotheses to test

- MED17 learns knock adaptation per cylinder and keeps it after the drive, so a tank of lower-octane fuel pulls timing everywhere,
  not only during a knock event. That would show as advance sitting below the baseline across all loaded cells
  (a steady long-term deficit), with few short sharp drops.
- Candidate stored values: the 5-byte tables `21 32`, `21 33`, `21 36`, `21 3D` (unknown, for example `21 32` = 45 28 58 07 3B).
  Compare them between snapshots taken on booster and non-booster tanks.

## Data still needed

1. Raw replies on ("Save raw replies with recordings") and Record during every drive.
2. Several drives on a tank with octane booster (the reference), then several on a tank without.
3. An ECU snapshot (Settings > Diagnostics > Save snapshot) at the start and end of each tank.
4. Ideally the same road / pulls each time so the same cells get filled.

## Gauge plan (once validated)

- Short-term timing deficit: best baseline advance for the current gear/RPM/MAP cell minus current advance, under load only.
- Long-term timing deficit: slow average of the short-term deficit across loaded samples (how much safety the ECU is applying overall).
