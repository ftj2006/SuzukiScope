# Task: merge the MotorData ZC33S decode into the field catalogue

You are updating SuzukiScope's bundled PID catalogue with data reverse-engineered from the MotorData
app. **Do not hand-pick fields.** Everything to apply is listed in
[`motordata-merge-plan.json`](motordata-merge-plan.json); this file explains how to apply it.

## Why
Several fields in the catalogue are unnamed ("Unconfirmed: Bank 1 channel A…") or mislabelled, and
the dashboard shows "Estimated" for fields with no verified decode. MotorData's decode for the ZC33S was
validated against real screen readings, so it can replace guesses and add missing status bits.

## Files
| File | Role |
|---|---|
| `core/src/jvmMain/resources/suzuki-fields-catalog.json` | **The file to change.** Array of `FieldDefinition` (see `core/.../field/FieldDefinition.kt`). |
| `reference/motordata-merge-plan.json` | **Source of truth for this task.** One row per MotorData parameter with an `action`. |
| `reference/MOTORDATA_ZC33S_PIDS.md` | Human-readable table + caveats. Read the "Unconfirmed" section first. |
| `reference/MOTORDATA_RE_NOTES.md` | How the data was derived. |

Nothing about which fields exist is hardcoded in Kotlin. **Change the JSON only**, unless a test shows a
real codec bug. Do not change `FieldDefinition`/`DecodeSpec`.

## Applying `motordata-merge-plan.json`
Process `entries[]`; scope is only entries whose id starts `engine.can.00.` or `abs.can.00.`
(the ZC33S layout; other ABS/engine variants such as `abs.can.261_56100_61mb_00` are different cars — leave them alone).

| `action` | What to do |
|---|---|
| `keep` | Decode already agrees. If `set.label` is present, replace the entry's `label` with it (this removes the "Unconfirmed: …" labels). Set `"verified": true`. |
| `update` | Apply `set.label`, `set.unit`, and `set.decode` to the entry named by `existingId`. Set `"verified": true`. |
| `add` | Append `entry` as-is (already has `id`, `request`, `decode`, `enabled:false`). Keep `"source":"motordata"`. |
| `conflict` | **Do not change the decode.** Only apply `set.label` if present. Add a short `//`-free note by recording the MotorData value in a new JSON key `"motordataDecode"` on that entry (the loader uses `ignoreUnknownKeys`). |
| `skip` | Do nothing; the plan row explains why. |

Rules that apply to every change:
- **Ids:** keep existing ids unchanged (users' saved settings key off them). New ids are pre-generated in the plan and follow the catalogue convention `<module>.can.00.<slug>_p<INDEX>` with a `b<bit>` suffix for bit fields.
- **Units:** use the catalogue's existing tokens (`celsius`, `percent`, `volt`, `kpa`, `kmh`, `rpm`, `A`, `degreeAngle`, `msec`, `gPerS`, `mpa`, `G`, `degreeCrankAngle`). The plan already maps MotorData units; three tokens do not exist yet (`degreeAngle/s`, `lPerH`, `lPer100km`). Check whether the UI has a unit-formatting table and add those three there, otherwise leave the new unit string as-is.
- **Gauge range:** for each `add` that is analog, set `gaugeMin`/`gaugeMax` from the physical range of the decode (e.g. a `percent` gauge 0–100). Status bits keep the defaults.
- **No duplicates:** `FieldRegistry.mergeCatalog` drops catalogue entries that read the same bytes as an earlier one (`dataKeys`). Before adding a bit field, check that it will not be silently dropped, and that an existing whole-byte entry for the same byte (e.g. engine `p15` "Fuel system") is not now redundant. If it is, keep the existing entry and skip the new bit entry rather than creating a duplicate gauge.
- **Do not enable new fields by default** (`enabled:false`), and do not touch `enabled`/`recordEnabled` on existing entries.

## Tests (required)
`reference/motordata-merge-plan.json` contains golden vectors: every row with `exactlyValidated: true` has
`live` (what MotorData displayed) and `liveRaw` (the raw byte/word that produces it).
Add a test in `core/src/commonTest` that, for each such row, builds a payload with `liveRaw` at the entry's
`skipBytes` (big-endian for `byteLength: 2`), runs it through `FieldCodec`, and asserts the result equals `live`
within 0.01. Run the module tests and the existing `DtcTest`/`FieldRegistry` tests; all must pass.
Also assert that no id in the catalogue is duplicated and the JSON still parses with `FieldRegistry`.

## Known unconfirmed — leave the decode alone
`engine p23` (injection time), `engine p49` (VVT), `abs p13` (pump voltage), `engine p124` (radiator fan).
These are `conflict`/`skip` rows because MotorData's decode could not be confirmed at idle/zero. Do not "fix" them.

## Out of scope
AT/CVT/K-Line modules, DTC text, and any other vehicle. Do not invent names or scales for fields that are
not in the plan.

## Definition of done
1. Catalogue JSON updated per the plan; entry count change = number of `add` rows (29), no ids removed.
2. New golden-vector test passes; existing tests pass.
3. A one-paragraph PR description listing counts of keep/update/add/conflict/skip actually applied.
