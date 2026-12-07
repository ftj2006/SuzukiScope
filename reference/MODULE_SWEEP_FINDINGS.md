# Full module sweep (ZC33S, 7 Dec 2026, ignition on, engine off, read-only)

Two `21 00`-`21 FF` sweeps five minutes apart plus `1A 80`-`1A 9F`, compared with the 4-5 Dec dumps (BCM and IPC have
6-8 dumps; ABS, PS and CSW two; the engine only today's two). Raw dumps: `probe-out/` (gitignored). Byte offsets count
the `61 xx` header. Everything under "reading" is **Unconfirmed**.

## Modules present
`discover` (all 18 CAN ids in the catalogue): 261, 263, 271, 274, 79A, 7E0 answer; the rest are silent.

| Module | Tables | Part number (`1A 8A`) | Other identification |
|---|---|---|---|
| ABS/ESP 261 | 28 | 56100-53R3* | 56110-53RJ*, 56100-52RA, "53R30" |
| Power steering 263 | 2 | 31390-68R0* | 31390-53R0 |
| BCM 271 | 16 | 36775-53RD* | 36785-53RA*, 36775-53RA |
| Cluster 274 | 28 | 34110-68RC* | 34110-52R0; software `21 30` "01.50.52.REL" |
| Combination switch 79A | 2 | 37210-74PA* | |
| Engine 7E0 | 25 | 33980-68R0* | ECM-053R0-0, date 2019-04-24, 10SW013616 / 10SW023195, `21 D0` Bosch MEDC17 |

## Reading of the tables
| Kind | Where |
|---|---|
| Event / freeze-frame records | ABS `21 80`-`87` (used), `88`-`8B` and `50`-`5E` (empty); engine `21 30`/`31`, `35`, `40`-`49`; BCM `21 CF`; cluster `21 C1` |
| Counters | engine `21 34`: engine starts and odometer |
| Calibration / software text | engine `21 D0`; cluster `21 30`, `21 40` (list 52R00-52R07); BCM `21 CA` "2530", `21 D5` "YSB00005" |
| Stable across all dumps (settings candidates) | BCM `A0`, `A1`, `B0`, `C3`, `CD`; cluster `20`, `22`-`24`; PS `C0`; CSW `30` |
| Blank in every dump | cluster `C2`-`C4`, `C7`-`C9`, `D0`, `D3`, `E0`-`EE` (mostly `00`/`FF`) |
| Changed between today's two sweeps | engine `00` 31, 33, 147, 149; PS `08` 35; BCM `00` 25-26; BCM `D0` 5, 8, `D1` 17, `D2` 13-15, 28, `D3` 9; cluster `02` 16 |

## Odometer-stamped records
Odometer today 52,098 km (`7E0 21 34`).

- ABS `21 80`-`87`: eight records. Data bytes (after `61 xx`) 17-19 are an odometer stamp (52,029 km for `84`-`87`,
  52,037 km for `80`-`83`); data bytes 7-10 look like four wheel speeds in km/h (for example 84, 84, 87, 88). Bytes 0-2
  (`020060`/`61`/`66`/`67`) look like the record type.
- Engine `21 35`: stamp 52,097 km.
- BCM `21 CF` and cluster `21 C1`: both stamped 50,840 km (`00C698`), so probably the same event.

## Open
- Decode the record types (compare with each module's trouble codes).
- Live values need a drive: ABS `00`, PS `08`, cluster `01`/`02`, BCM `00`/`08`. The sweep was static.
- The second sweep missed one read each of ABS `00` (answers again) and cluster `30`.

## Public information on the engine IDs (searched 7 Dec 2026)
Only tuning-file sellers and forums; nothing official from Suzuki or Bosch.
- **10SW013616**: listed as a Bosch MED17.9.63 software for the Swift 1.4 T (140 PS) and Vitara 1.4 (cartelematics.fr,
  automoto-firmware.com). A 2020 NefMoto thread, "Med17.9.63 Suzuki, SW 10SW013616", asks for its map definitions,
  so it is a known base software among tuners.
- **10SW023195**: one firmware listing pairs it with 10SW013616 and 33980-68R0 as an "original" Swift file; 10SW023196
  is listed for a 2018 Swift 1.4. Probably the calibration (data set) on top of the 10SW013616 program (inference).
- **33980-68R0**: no catalogue hit. HKS's ZC33S Flash Editor listed ECU ID 33980-67R0 for the 6MT, so 68R0 is
  probably a later or regional variant (unconfirmed).
- **"Hattori"** in engine `21 D0`: no public match.
- These IDs can't show a remap: tuners usually leave them unchanged. Comparing the calibration checksum or data with a
  stock file would; we can't read those.

Sources: nefariousmotorsports.com/forum/index.php?topic=17821, cartelematics.fr/ecu/fullecu/s2-modele-MED17.9.63.html,
automoto-firmware.com (Suzuki Swift tag), hks-power.co.jp/en/product_db/electronics/db/21915.

## In the app
Diagnostics → Module identity → "Read module IDs" reads `1A 80`-`9F` from the engine and every CAN module that answers
(read-only), shows the readable values and can share them as text.

## Stock file comparison (7 Dec 2026)
Paul has a 4 MB stock read ("ori", `SXXX196B.ori`, kept in Google Drive only; **never commit it**: the repo is public).
- File: program **10SW013616** (same as the car), data set **10SW023196**, part **33980-68R1*** on base 33980-68R0,
  `ECM-053R0-0`, MED17.9.63 on a TriCore 1793, boot block SB_V25.00.00. Also lists 33980-64R7.
- Car (`1A 8A`/`8E`/`9E`/`9F`): 33980-68R0*, data set **10SW023195**. So the file is the next Suzuki revision of the
  calibration (68R0 -> 68R1, 023195 -> 023196), not an exact stock copy of this car. A dealer update to 68R1 would
  overwrite the current tune.
- The car's `21 D0` text ("Hattori", "Bosch.GS_248_0167.SwitchOver.MEDC17.V001") is not in the file. It may sit outside
  the dumped flash area; unconfirmed.
- SZ Viewer has no part-number-specific data lists for this car's modules (its lists are for 36770-61M, 31390-61M,
  56100-61MB, 33980-55P2 and others), so the generic tables apply.
