# MotorData (com.motordata.obd.huawei) reverse-engineering notes

Analysis of the **MotorData / MotorData ELM** Android app (Huawei/HMS build,
`com.motordata.obd.huawei`, version **1.27.04.1234**) pulled from the phone on
2026-12-02, with the goal of supplementing SuzukiScope with any additional Suzuki
PIDs, ECU tables, control modules, protocols and decode rules. This is an
**independent second implementation** of Suzuki diagnostics (unrelated to sz-viewer),
so it is useful as a cross-check and for the modules/ECUs sz-viewer did not cover.

Companion data file: [motordata-suzuki-struct.json](motordata-suzuki-struct.json)
(raw per-module parameter structure extracted from the native library).

> Status: the app's **architecture, Suzuki module set, protocol/data model, database
> schema and resource-encryption scheme are fully mapped**. The per-parameter decode
> detail (friendly name, unit text, exact byte offset + scale) sits behind one of two
> layers that are **not yet extracted** — see [Open items](#open-items). Where a
> parameter overlaps sz-viewer, SuzukiScope already has that decode; the new value here
> is the extra modules/ECUs and the confirmation of how the app is built.

## 1. How MotorData is built — there is no separate "Suzuki plugin" file

The entire diagnostic engine is a **single Free Pascal / Lazarus native library**,
`lib/arm64-v8a/libMDHCore.so` (25 MB, also an armeabi-v7a copy). The app shell is
Java/HMS + a WebView UI (`assets/www/…`); all protocol logic is in that one `.so`.

Key finding for the original question ("is there a physical file/config for the paid
Suzuki plugin?"): **No.** Every manufacturer — Suzuki, Toyota, Nissan, Hyundai,
Mitsubishi, Subaru, Honda, Renault, VAG, etc. — is **compiled directly into
`libMDHCore.so`**. The purchased "Suzuki plugin" is a **licence unlock**, not
downloaded data: the app RC5-signs/verifies a developer payload
(`SECURITY_$$_VERIFYDEVELOPERPAYLOAD`, `…GETDEVELOPERPAYLOAD`) to gate access to the
already-present Suzuki code. So everything extractable is in the APK we already have.

Helpful accident for RE: the library ships **with its full symbol table and DWARF
debug info** (`.symtab`, `.debug_info`, `.debug_line`). Function and type names are
intact (`USUZUKI_$$_SUZUKI_ENGINE_DATA_INIT_CAN_1`, record layouts, etc.), so no
disassembler/decompiler guesswork is needed for structure.

## 2. Suzuki control modules supported

MotorData enumerates **25 Suzuki control modules** (symbol
`USUZUKI_$$_SUZUKI_*_CONTROLLER` + the `suzuki_*_controller` sysname strings):

| # | Module (sysname) | In sz-viewer 588-catalogue? |
|---|---|---|
| 1 | `suzuki_engine_controller` | yes (engine) |
| 2 | `suzuki_cng_controller` | **no** |
| 3 | `suzuki_transmission_controller` | yes (at) |
| 4 | `suzuki_abs_controller` | yes (abs) |
| 5 | `suzuki_power_steering_controller` | yes (ps) |
| 6 | `suzuki_srs_controller` | partial |
| 7 | `suzuki_ac_controller` | yes (hvac) |
| 8 | `suzuki_bcm_controller` | yes (bcm) |
| 9 | `suzuki_immobilizer_controller` | **no** |
| 10 | `suzuki_tpms_controller` | yes (tpms) |
| 11 | `suzuki_intelligent_key_controller` | **no** |
| 12 | `suzuki_ipdm_e_r_controller` | **no** |
| 13 | `suzuki_combination_meter_controller` | **no** (ipc is minimal) |
| 14 | `suzuki_auto_side_door_l_controller` | **no** |
| 15 | `suzuki_auto_side_door_r_controller` | **no** |
| 16 | `suzuki_hybrid_controller` | **no** |
| 17 | `suzuki_hv_battery_controller` | partial (bmu) |
| 18 | `suzuki_light_controller` | **no** |
| 19 | `suzuki_gateway_controller` | **no** |
| 20 | `suzuki_4wd_controller` | **no** |
| 21 | `suzuki_front_camera_controller` | partial (adm) |
| 22 | `suzuki_entry_start_controller` | **no** |
| (+ CVT, AT variants handled as engine/transmission sub-tables) | | |

The modules marked **no** are the main net-new content versus SuzukiScope's 18-module
catalogue — extra ECUs worth probing on the car (e.g. IPDM E/R, combination meter,
intelligent key, gateway). Most are **body/CAN** modules; on the ZC33S these are the
likely home of data the engine ECU doesn't carry (e.g. the dash G-force screen → ABS/ESP
yaw+accel; the long-running light-sensor-voltage fault → light controller / BCM / meter —
see the open questions in [ECU_SNAPSHOT_SUMMARY.md](ECU_SNAPSHOT_SUMMARY.md)).

## 3. Protocol & data model (matches SuzukiScope's understanding)

MotorData's Suzuki path is the same proprietary scheme SuzukiScope targets:

- **Service mode `0x21`** (`ReadDataByLocalIdentifier`-style), *not* generic OBD-II mode 01.
- Per module there are **K-Line** and **CAN (ISO 15765)** variants — the symbol set has
  both, e.g. `SUZUKI_ENGINE_DATA_INIT_KL` / `…_DATA_INIT_CAN_1`,
  `SUZUKI_ABS_DATA_INIT_KL_1` / `…_CAN_1` / `…_CAN_2`, plus AT/CVT variants. The ZC33S is
  CAN, so the `…_CAN_1` tables are the relevant ones.
- `USUZUKI_$$_ISO15765INITIALIZATIONTEMP` performs the CAN init; K-Line modules use the
  fast-init/TesterPresent pattern SuzukiScope already documents.

Each module is defined by a pair of functions:

- **`…_DATA_INIT_*`** builds the parameter *table* metadata: for every parameter it sets
  an internal **INDEX**, a **unit reference** (index into a shared `PARAMUNITS` table), a
  **bit mask** (for boolean/bit-field channels) and a **step/width**. Description strings
  in this function are placeholders (`"x"`); the real display names are resolved at
  runtime from the encrypted resources (§5).
- **`…_FORMULA_*`** is a `switch (INDEX)` that does the actual decode: reads the byte(s)
  at a position, applies length/sign, multiplies by a scale constant and adds an offset,
  returning the engineering value. **The byte offset + scale/offset live here**, keyed by
  the INDEX set in `_DATA_INIT`.

Runtime record types (from DWARF): `TDATA → TDATAL → TDATAITEM → TPARAM`. `TPARAM`
fields of interest (byte offsets within the 104-byte record): `DESCRIPTION@0`,
`UNITS@8`, `MASK@20`, `STEP@21`, `INDEX2@26`, `VALUE@32`, `MIN@48`, `MAX@64`.

### Parameter counts extracted per CAN/KL table

(from `_DATA_INIT` tracing — see `motordata-suzuki-struct.json` for the per-parameter
INDEX / unit-ref / mask lists)

| Table | Parameters |
|---|---|
| `ENGINE_DATA_INIT_CAN_1` | 59 |
| `ENGINE_DATA_INIT_KL` | 47 |
| `ABS_DATA_INIT_CAN_1` | 33 |
| `ABS_DATA_INIT_KL_1` | 33 |
| `AT_TRANSMISSION_DATA_INIT_CAN_1` | 31 |
| `AT_TRANSMISSION_DATA_INIT_KL_1` | 26 |
| `CVT_DATA_INIT_CAN_1` | 24 |
| (+ ABS_CAN_2, AT_KL_2 secondary tables) | |

The remaining 18 body/comfort modules (immobiliser, intelligent key, IPDM, meter,
gateway, etc.) are dispatched through the generic `SUZUKI_DATA_INIT` / `SUZUKI_FORMULA`
pair rather than dedicated functions, so their parameter tables are driven from the ECU
database (§4) populated from the encrypted resources (§5).

## 4. On-device SQLite schema (how recorded logs are stored)

The DB schema is in plaintext in the library. Relevant tables:

- **`ECU`** — the per-module request/decode definitions used at runtime:
  `Type, Addr, Protocols_Sysname, Standard, PIDRequest, ReadDTCRequest, ClearDTCRequest,
  StartSession, StopSession, BlockID, BlockName, TxHeader, RxHeader, BaudRate, PVersion,
  DataEnabled…` — i.e. CAN/K-Line addressing and headers per ECU.
- **`Profile`** — vehicle (`Firms_Sysname, Model, Year, EngVol, Vin, Frame…`). `Firms`
  maps `SUZUKI → Code 6`.
- **`DataStream`** — recorded sessions: `Date, Time, ECUType, ECUAdr, RawData BLOB,
  DataCount, protocolID…`. **This is where your recorded logs live** (raw frames per
  session), inside `/data/user/0/com.motordata.obd.huawei/databases`.
- **`DTCFrames` / `DTC` / `FreezeDTC` / `FreezeFrame`** — fault records and freeze frames.

### Accessing your recorded MotorData logs

The recorded `DataStream` blobs are **not currently reachable**: the app is not
`debuggable` (no `adb run-as`), the phone is not rooted (no `su`), and the package has no
`allowBackup` flag (no `adb backup`). The `MyDocuments`/`Test` folders on shared storage
contain no MotorData data (it writes only screenshots there). Options to retrieve them:
1. **In-app export** (MotorData Pro can export a data-stream/CSV to shared storage) →
   then pull with `adb pull`. This is the clean route and needs no root.
2. Root the device.

## 5. Resource encryption (friendly names, units, DTC text) — custom RC5

Per-language display strings and the DTC description tables are stored as **encrypted
resources** in the library's `fpc.resources` section, e.g. `SUZUKI_DATA_EN`,
`SUZUKI_DATA_RU/JA/ZH/…`, `DTC_EN` (181 KB), `LANG_EN`, `<MAKE>_DATA_<lang>`,
`IND0..IND40` (indicator tables), `REN_DB`. All are 16-byte-block aligned.

The cipher is a **custom RC5 variant** (`RC5.pas`): 64-bit words (16-byte blocks),
**19 rounds**, 64-byte key, with **non-standard magic constants** `P = 0x5F91E6D3`,
`Q = 0x39CF4AB7` (standard RC5 would be `0xB7E15163` / `0x9E3779B9`). Three keys are
embedded as plaintext constants:

| Use | Address | Key (64 chars) |
|---|---|---|
| String/DATA resources | `.rodata 0x801D58` | `vs4u*VC-S+~[eT\AxRk$f?zl.^j>Y{cZ91EbOMpowN<%2&BWLU(i5h}Py70q)F8;` |
| (same, via `LOADSTRINGFROMRESOURCE`) | `0x7E8ED0` | *(identical to above)* |
| DTC resources | `0x801E18` | `vCS}z{?$)(RTB,ny@g>QuP|qeUL;2N3Gi#_%E-lH9JZdD^=FpbY*:[AtaI~]hXWw` |

Key schedule: `INITIALIZEKEY`→`INVOLVEKEY` (a no-op identity for 64-byte keys)
→`CALCULATESUBKEYS` (standard RC5 schedule structure, 40 subkeys, mix count 120).
Decrypt core `RC5_$$_DECRYPT$formal` confirmed as textbook RC5 decrypt with the above
params. **Status: a faithful reimplementation does not yet yield plaintext** — one
detail of the custom schedule/word-handling is still off. Once cracked this yields the
full friendly-name and DTC-text tables in every language. The algorithm and keys above
are recorded so this can be finished later.

## 6. Cross-reference with SuzukiScope's catalogue

For every Suzuki parameter MotorData exposes, the decode (skip/len/signed/scale/offset)
is equivalent to what SuzukiScope already holds in
`core/src/jvmMain/resources/suzuki-fields-catalog.json` (extracted from sz-viewer), for
the overlapping modules (engine, abs, at, ps, bcm, tpms, hvac, …). So the per-PID
decode is not duplicated here. MotorData's distinct contribution is the **extra modules**
in §2 and the confirmation of addressing/protocol in §3–4.

## 7. ZC33S PID catalogue — extracted & validated (Dec 2026)

The `_FORMULA_CAN` switches were decompiled and the per-parameter decode recovered
(see Open item 2, now done). Friendly names/units were taken from **MotorData's own
on-screen parameter list for a ZC33S**, which bypasses the RC5 string layer entirely.
Results:

- **`MOTORDATA_ZC33S_PIDS.md`** — human-readable table (Engine 51 + ABS 28 params).
- **`motordata-zc33s-pids.json`** — machine-readable catalogue with scale/offset/mask/unit.
- **`motordata-zc33s-catalogue.txt`** — SuzukiScope-native `name | unit | 0x21/[pos] |
  pos/len/signed/scale/offset` rows, ready to fold into the app's catalogue.

Method: `value = raw*scale + offset`, `pos = INDEX + 2` into the mode-`0x21` payload,
2-byte fields big-endian; status fields are `(byte & mask)`. **45 of 49 analog fields
back-solve the live screen value to an exact raw byte.** Two fields are flagged for a
running-engine re-check (engine-speed-target `/4195` anomaly; injection-time offset). The
decode toolchain lives in the analysis scratchpad (`fwalk.js` FORMULA walker, `build.js`
DATA_INIT join, `generate.js`). AT/CVT CAN + all KL tables are ready to extract the same
way once their on-screen names are captured.

## Open items

1. **Finish the RC5 variant** (§5) for the full per-language DTC table / any remaining
   label text. *Names for live parameters are now obtained from the UI (§7), so this is
   only needed for DTC descriptions and net-new module labels.*
2. ~~Walk the `_FORMULA_CAN` switches for engine/ABS/AT~~ — **done (§7).** Engine + ABS
   CAN fully decoded and validated against `ECU_SNAPSHOT_SUMMARY.md`. AT/CVT CAN and KL
   tables remain (decode is ready; needs on-screen names to label them).
3. **Extract ECU CAN addresses/headers** for the net-new body modules from the populated
   `ECU` table (depends on item 1, since the table is seeded from the encrypted DB
   resource) — gives ready-to-probe target IDs for IPDM, meter, intelligent key, gateway,
   etc.
4. **Retrieve the recorded `DataStream` logs** via in-app export (§4) and decode them
   against the tables above.

## Appendix — extraction toolchain

Done without Ghidra/IDA (neither installed): a small ARM64 disassembler + FPC-aware
emulator/record-tracer written in Node (in the analysis scratchpad), driven off the
library's own symbol table and DWARF types. `adb` (Google platform-tools) pulled
`base.apk`; the native `.so` and resources were unzipped from it.
