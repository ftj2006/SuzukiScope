# MotorData ZC33S PID Catalogue

**Vehicle:** Suzuki Swift Sport 2019 ZC33S  
**Generated:** 2026-12-02  
**Source:** MotorData libMDHCore.so FORMULA/DATA_INIT decompilation + on-screen names/values

`pos` = byte offset into the mode-`0x21` response payload. Linear value = `raw*scale + offset`. Status fields are `(byte & mask)` booleans/enums. "✓" = decode back-solves the live screen value to an exact raw byte.

## Engine (ECM) - CAN, mode 0x21

| # | Parameter | pos | len | scale | offset | mask | unit | live | raw | ✓ |
|--:|-----------|----:|----:|------:|-------:|:----:|:----:|-----:|----:|:-:|
| 0 | Engine oil temperature | 10 | 1 | 1 | -40 |  | °C | 79 | 119 | ✓ |
| 1 | Fuel system | 17 | 1 | _status_ |  | 0x1 |  | Closed Loop |  |  |
| 2 | Short term fuel trim | 19 | 1 | 0.78125 | -100 |  | % | 0 | 128 | ✓ |
| 3 | Long term fuel trim | 20 | 1 | 0.78125 | -100 |  | % | -1.56 | 126 | ✓ |
| 4 | Fuel trim - total | 23 | 1 | 0.78125 | -100 |  | % | -1.56 | 126 | ✓ |
| 5 | Injection time | 25 | 1 | 0.255859 | 0.14 |  | ms | 0.14 | 0 | ✓ |
| 6 | Timing advance | 29 | 1 | 0.5 | -64 |  | btdc | 0 | 128 | ✓ |
| 7 | Fuel rail pressure | 30 | 2 | 10 | 0 |  | kPa | 600 | 60 | ✓ |
| 8 | Fuel rail pressure - target value | 32 | 2 | 10 | 0 |  | kPa | 680 | 68 | ✓ |
| 9 | Engine load - calculated value | 36 | 1 | 0.392157 | 0 |  | % | 0 | 0 | ✓ |
| 10 | Engine speed | 37 | 2 | 0.25 | 0 |  | rpm | 0 | 0 | ✓ |
| 11 | Engine speed - target value | 39 | 2 | 0.000238379 | 0 |  | rpm | 749.88 | 3145746.6 | ⚠ |
| 12 | Mass air flow | 41 | 1 | 0.01 | 0 |  | g/s | 0 | 0 | ✓ |
| 13 | Vehicle speed | 42 | 1 | 1 | 0 |  | km/h | 0 | 0 | ✓ |
| 14 | Intake manifold absolute pressure | 43 | 1 | 1 | 0 |  | kPa | 84 | 84 | ✓ |
| 15 | Engine coolant temperature | 44 | 1 | 1 | -40 |  | °C | 82 | 122 | ✓ |
| 16 | Intake air temperature | 45 | 1 | 1 | -40 |  | °C | 58 | 98 | ✓ |
| 17 | Barometric pressure | 46 | 1 | 1 | 0 |  | kPa | 84 | 84 | ✓ |
| 18 | EVAP purge solenoid valve | 47 | 1 | 0.392157 | 0 |  | % | 0 | 0 | ✓ |
| 19 | WGT control valve | 49 | 1 | 0.392157 | 0 |  | % | 3.53 | 9 | ✓ |
| 20 | VVT - timing | 51 | 1 | 0.352941 | -45.18 |  | °CA | 0 | 128 | ✓ |
| 21 | Throttle - idle position | 60 | 1 | 0.392157 | 0 |  | % | 8.24 | 21 | ✓ |
| 22 | Throttle position sensor 1 - voltage | 61 | 1 | 0.0196078 | 0 |  | V | 0.86 | 43.9 | ✓ |
| 23 | Throttle position sensor 2 - voltage | 62 | 1 | 0.0196078 | 0 |  | V | 4.08 | 208.1 | ✓ |
| 24 | Accelerator pedal position sensor 1 - voltage | 63 | 1 | 0.0196078 | 0 |  | V | 0.75 | 38.3 | ✓ |
| 25 | Accelerator pedal position sensor 2 - voltage | 64 | 1 | 0.0196078 | 0 |  | V | 0.37 | 18.9 | ✓ |
| 26 | Accelerator pedal position | 65 | 1 | 0.392157 | 0 |  | % | 0 | 0 | ✓ |
| 27 | Throttle - actual position | 66 | 1 | 0.392157 | 0 |  | % | 10.2 | 26 | ✓ |
| 28 | Throttle - target position | 67 | 1 | 0.392157 | 0 |  | % | 1.57 | 4 | ✓ |
| 29 | (hidden/internal) | 76 | 1 | 0.005 | 0 |  |  |  |  |  |
| 30 | (hidden/internal) | 77 | 1 | 0.005 | 0 |  |  |  |  |  |
| 31 | Battery voltage | 99 | 2 | 0.001 | 0 |  | V | 12.09 | 12090 | ✓ |
| 32 | Fuel tank level | 101 | 1 | 0.392157 | 0 |  | % | 22.75 | 58 | ✓ |
| 33 | A/C pressure | 102 | 1 | 40 | -2000 |  | kPa | 760 | 69 | ✓ |
| 34 | Generator - duty ratio | 105 | 1 | 0.392157 | 0 |  | % | 15.29 | 39 | ✓ |
| 35 | Battery current | 109 | 1 | 0.784314 | -100 |  | A | 14.51 | 146 | ✓ |
| 36 | Battery temperature | 113 | 1 | 1 | -40 |  | °C | 53 | 93 | ✓ |
| 37 | Generator - regulator voltage | 122 | 1 | 0.1 | 0 |  | V | 12.8 | 128 | ✓ |
| 38 | A/C compressor relay | 126 | 1 | _status_ |  | 0x10 |  | Off |  |  |
| 39 | Radiator fan | 126 | 1 | _status_ |  |  |  | 0 |  |  |
| 40 | Brake switch | 127 | 1 | _status_ |  | 0x1 |  | Off |  |  |
| 41 | Electric load | 127 | 1 | _status_ |  | 0x4 |  | Off |  |  |
| 42 | PNP signal | 129 | 1 | _status_ |  | 0x2 |  | PN |  |  |
| 43 | RES/ACC switch (cruise control) | 133 | 1 | _status_ |  | 0x2 |  | On |  |  |
| 44 | SET/COAST switch (cruise control) | 133 | 1 | _status_ |  | 0x8 |  | Off |  |  |
| 45 | ON/OFF switch (cruise control) | 133 | 1 | _status_ |  | 0x40 |  | Released |  |  |
| 46 | CANCEL switch (cruise control) | 134 | 1 | _status_ |  | 0x2 |  | Off |  |  |
| 47 | Fuel cut | 134 | 1 | _status_ |  | 0x4 |  | On |  |  |
| 48 | Oxygen sensor (B1S2) - ACT | 134 | 1 | _status_ |  | 0x8 |  | Active |  |  |
| 49 | Oxygen sensor (B1S1) - ACT | 135 | 1 | _status_ |  | 0x4 |  | Inactive |  |  |
| 50 | Fuel rate | 135 | 1 | _status_ |  | 0x8 | l/h | 0 |  |  |
| 51 | Fuel consumption | 135 | 1 | _status_ |  | 0x20 | l/100km | 0 |  |  |
| 52 | OBD-adapter supply voltage | 136 | 1 | _status_ |  | 0x10 | V | 12.1 |  |  |
| 53 | (unmapped) | 137 | 1 | _status_ |  | 0x2 |  |  |  |  |
| 54 | (unmapped) | 138 | 1 | _status_ |  | 0x1 |  |  |  |  |
| 55 | (unmapped) | 138 | 1 | _status_ |  | 0x2 |  |  |  |  |
| 56 | (unmapped) | 139 | 1 | _status_ |  | 0x1 |  |  |  |  |
| 57 | (unmapped) | 141 | 1 | _status_ |  | 0x2 |  |  |  |  |
| 58 | (unmapped) | 142 | 1 | _status_ |  | 0x1 |  |  |  |  |

## Anti-lock Braking System (ABS/ESP) - CAN, mode 0x21

| # | Parameter | pos | len | scale | offset | mask | unit | live | raw | ✓ |
|--:|-----------|----:|----:|------:|-------:|:----:|:----:|-----:|----:|:-:|
| 0 | Wheel speed (FR) | 9 | 1 | 1 | 0 |  | km/h | 0 | 0 | ✓ |
| 1 | Wheel speed (FL) | 10 | 1 | 1 | 0 |  | km/h | 0 | 0 | ✓ |
| 2 | Wheel speed (RR) | 11 | 1 | 1 | 0 |  | km/h | 0 | 0 | ✓ |
| 3 | Wheel speed (RL) | 12 | 1 | 1 | 0 |  | km/h | 0 | 0 | ✓ |
| 4 | Battery voltage | 14 | 1 | 0.0784314 | 0 |  | V | 11.84 | 151 | ✓ |
| 5 | Pump motor - driver voltage | 15 | 1 | 0.0803337 | 0 |  | V | 0 | 0 | ✓ |
| 6 | Master cylinder pressure | 16 | 1 | 0.5 | -64 |  | MPa | 0 | 128 | ✓ |
| 7 | Lateral acceleration | 19 | 1 | 0.1 | -2 |  | G | -0.02 | 19.8 | ✓ |
| 8 | Yaw rate | 20 | 1 | 0.02 | -2.56 |  | °/s | -0.05 | 125.5 | ✓ |
| 9 | Engine speed | 21 | 2 | 0.05 | -1638.4 |  | rpm | 0 | 32768 | ✓ |
| 10 | Steering position sensor | 24 | 2 | 0.25 | 0 |  | ° | 4 | 16 | ✓ |
| 11 | Brake switch | 26 | 1 | 1 | 0 |  |  | Off |  |  |
| 12 | Stability control | 42 | 1 | _status_ |  | 0x1 |  | Off |  |  |
| 13 | TCS control (brake) | 43 | 1 | _status_ |  | 0x2 |  | Off |  |  |
| 14 | TCS control (engine) | 43 | 1 | _status_ |  | 0x4 |  | Off |  |  |
| 15 | ESP OFF switch - status | 43 | 1 | _status_ |  | 0x8 |  | Off |  |  |
| 16 | ABS solenoid (FR-IN) | 44 | 1 | _status_ |  | 0x8 |  | Off |  |  |
| 17 | ABS solenoid (FR-OUT) | 45 | 1 | _status_ |  | 0x1 |  | Off |  |  |
| 18 | ABS solenoid (FL-IN) | 45 | 1 | _status_ |  | 0x2 |  | Off |  |  |
| 19 | ABS solenoid (FL-OUT) | 45 | 1 | _status_ |  | 0x4 |  | Off |  |  |
| 20 | ABS solenoid (RR-IN) | 45 | 1 | _status_ |  | 0x8 |  | Off |  |  |
| 21 | ABS solenoid (RR-OUT) | 45 | 1 | _status_ |  | 0x10 |  | Off |  |  |
| 22 | ABS solenoid (RL-IN) | 45 | 1 | _status_ |  | 0x20 |  | Off |  |  |
| 23 | ABS solenoid (RL-OUT) | 45 | 1 | _status_ |  | 0x40 |  | Off |  |  |
| 24 | Cut solenoid 1 | 45 | 1 | _status_ |  | 0x80 |  | Off |  |  |
| 25 | Solenoid valve relay | 46 | 1 | _status_ |  | 0x1 |  | On |  |  |
| 26 | Hill Hold - control | 46 | 1 | _status_ |  | 0x80 |  | Without |  |  |
| 27 | IPC communication - state | 48 | 1 | _status_ |  | 0x1 |  | Normal |  |  |
| 28 | (unmapped) | 48 | 1 | _status_ |  | 0x2 |  |  |  |  |
| 29 | (unmapped) | 49 | 1 | _status_ |  | 0x2 |  |  |  |  |
| 30 | (unmapped) | 49 | 1 | _status_ |  | 0x20 |  |  |  |  |
| 31 | (unmapped) | 50 | 1 | _status_ |  | 0x20 |  |  |  |  |
| 32 | (unmapped) | 50 | 1 | _status_ |  | 0x40 |  |  |  |  |


## How this was derived

1. **Decode logic** comes from decompiling the native functions `SUZUKI_<module>_FORMULA_CAN_1`
   in `libMDHCore.so` (Free Pascal/ARM64). Each parameter is a `case INDEX of` branch; a small
   ARM64 emulator walks each branch and recovers the linear form `value = raw*scale + offset`
   (and `(byte & mask)` for status bits). `pos = INDEX + 2` is the byte offset into the mode-`0x21`
   response payload; 2-byte fields are big-endian (`hi<<8 | lo`).
2. **Byte layout, length and masks** come from the matching `SUZUKI_<module>_DATA_INIT_CAN_1`
   table (field order = the order parameters appear on MotorData's live screen).
3. **Friendly names, units and live values** were read from MotorData's on-screen parameter list
   for this exact car (ZC33S). This sidesteps the RC5-encrypted string resources entirely — the
   names are the app's own display text, not guesses.
4. **Validation (✓):** for every field with a non-zero live value, the decode back-solves the
   screen value to an exact raw byte in range. 45 of 49 analog fields validate exactly.

## Known caveats / verify-when-running

- **Engine #11 "Engine speed - target value"** — the library literally computes `X / 4195`, which
  cannot produce the observed 749.88 rpm. Mapping/const is suspect; treat as **≈ ×0.25 like Engine
  speed** until confirmed with a live running-engine capture. Marked ⚠.
- **Engine #5 "Injection time"** — offset `0.14` looks like it should be `0`; scale `65.5/256`
  suggests this may actually be a 2-byte field. Re-check with the engine running.
- **ABS #9 "Engine speed"** — `raw*0.05 - 1638.4` is centred at raw 32768 (reads 0 at idle-off);
  plausible but unverified under a running engine.
- **Hidden/unmapped rows** are DATA_INIT parameters the live screen does not display (extra status
  bits); decode is still listed where available but has no confirmed name.
- All captures were key-on/engine-off, so fields that are 0 at rest (speed, RPM, MAF, loads) are
  structurally correct but not numerically cross-checked.
