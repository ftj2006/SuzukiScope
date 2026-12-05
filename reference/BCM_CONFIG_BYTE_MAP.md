# BCM config byte map (ZC33S, read-only candidates, 2026-12-05)

Read-only analysis. This maps each dealer-codable BCM setting from the service manual
"Scan Tool Utility Table" (file `AENLSB0AA204009`, SWIFT_A2L310_A2L412_A2L414/AENLSB0A)
to the most likely byte in the BCM (CAN id `0x271`) `21 xx` read tables. **Nothing here is
confirmed.** Writing config needs the `27 02 <key>` security key, which we do not have, so no
setting could be toggled and re-read. Every candidate below is inferred only from where a stable
byte sits and whether its current value lands in the setting's expected value domain. Treat the
specific offsets as hypotheses; the only way to confirm any of them is to have a dealer tool change
the one setting and diff a fresh `21 xx` dump (see "How to confirm" per row).

## Offset convention
`offset N` = the N-th byte of the raw `21 xx` response, counting the header: offset 0 = `61`,
offset 1 = the table id, offset 2 = first data byte. This matches `reference/BODY_MODULE_FIELD_FINDINGS.md`
(e.g. BCM `2108` offset 48 = indicator bits). Values below are from the newest sweep
`probe-out/20261205-115014-sweep/271-sweep.txt`; stability was checked across 11 dumps
(8 `*-sweep` + 3 `*-abc`).

## Where config most likely lives: tables 21D4 / 21D5
`21D4` and `21D5` are near-identical 104-byte tables that both carry the signature bytes
`55 AA` (D4 offset 6-7; D5 offset 6-7 and again 65-66) - a classic stored-config / EEPROM-image
marker not seen in any other BCM table. Inside them is a compact run of small, enum-looking,
mostly-stable bytes at offsets 18-29 and 32-40. `21D5` is almost entirely stable across all 11
reads (only offsets 2-3 header, 18, 45 move); `21D4` holds the same fields but several of its
copies drift read-to-read (offsets 5, 27, 32-40, 45, 83, 91-92 marked VAR), so `21D4` looks like a
live working copy and `21D5` like the settled stored image. Candidates are therefore quoted
against `21D5`, with the `21D4` twin noted where it exists.

## Candidate table

| Setting | Manual values | Candidate table.offset[.bit] | Current value | Confidence | How to confirm |
|---|---|---|---|---|---|
| Turn Signal Light | 0 / +1 / +2 / +3 (flash 1-4x) | `21D5` offset 23 (twin `21D4` off 23) | `04` | medium | `04` = 4 flashes = "+3". Set to 0/+1/+2 with the scan tool, re-dump `21D5`; the byte should read `01/02/03`. |
| Door Unlock | 1 Action / 2 Action | `21D5` offset 26 (twin `21D4` off 26) | `02` | medium | `02` fits "2 Action". Switch to 1 Action and re-dump; expect `01`. |
| Keyless Start System | ON / OFF | `21D5` one of offsets 19-28 (boolean cluster) | `01` (if active) | guess | Toggle Keyless Start OFF, diff `21D4`+`21D5`; the single byte that flips `01<->00` is it. |
| Remote Controller Battery Warning | Disabled / Active | `21D5` one of offsets 19-28 (boolean cluster) | `01`/`00` | guess | Flip this one setting only, diff `21D5`; identifies its byte. |
| Security Alarm | Disabled / Active | `21D5` one of offsets 19-28 (boolean cluster) | `01`/`00` | guess | Flip only this setting, diff `21D5`. |
| Daytime Running Light | Disabled / Active | `21D5` one of offsets 19-28 (boolean cluster) | `01`/`00` | guess | Flip only DRL, diff `21D5`. |
| Answer-back (outside buzzer) | Disabled / Active | `21D5` one of offsets 19-28 (boolean cluster) | `01`/`00` | guess | Flip only Answer-back, diff `21D5`. |
| Remote Controller Area Warning | Disabled / Active | `21D5` one of offsets 19-28 (boolean cluster) | `01`/`00` | guess | Flip only this setting, diff `21D5`. |
| High Beam Assist | Disabled / Active | `21D5` one of offsets 19-28 (boolean cluster) | `01`/`00` | guess | Flip only HBA, diff `21D5` (also watch `21D4` off 27, which already drifts). |
| Guide Me Light to Car | 0 / 10 / 15 / 20 / 25 s | `21D5` offset 29 / 34 / 39 / 40 (`0E` `10` `05` `12`) | no clean match | guess | No stable byte holds 0/10/15/20/25 (0x00/0A/0F/14/19) or a clean 0-4 index. Step the time through all values; the byte that tracks it monotonically is it. |
| Guide Me Light to Home | 0 / 10 / 15 / 20 / 25 / 30 s | `21D5` offset 29 / 34 / 39 / 40 | no clean match | guess | Same method as Guide Me to Car; expect a second byte adjacent to it. |

The offset-19-28 boolean cluster in `21D5` is: 19:`01` 20:`01` 21:`01` 22:`01` 23:`04`(turn sig)
24:`00` 25:`01` 26:`02`(door unlock) 27:`00` 28:`01`. The `01`/`00` bytes here are the right count
and shape for the seven Active/Disabled + ON/OFF flags, but which flag is which cannot be told apart
without toggling them one at a time.

## Unmapped settings (no plausible stored-config byte)
- **Dead Lock Control Test** - an actuator self-test the scan tool *runs*, not a value it stores, so it has no config byte.
- **Guide Me Light to Car / to Home** - listed above as guesses only; no stable byte matches the seconds or index value domain, so effectively unmapped until toggled.

## Bytes excluded as NOT config (change on their own across the 11 reads)
These moved between dumps with nothing touched, so they are live sensor / voltage / temperature /
counter / min-max-history values, not coding:
- **`2100` / `21D0`** (live data block): temp/voltage/door/light bytes - e.g. `2100` off 18,24,25,27,35,49,51,62,64; `21D0` off 2,5,6,7,16,20,25,27,41,42,45,50,52,59,60,63,65.
- **`2108`** off 3,4,6,7,43,50 drift; off 48 bit4/5/6 are live indicator state (per field-findings), not config.
- **`21D1` / `21D2` / `21D3`**: `2828`/`27-28` headers plus many `3E->3F` and `BA..BF` bytes that creep on their own - these are min/max or running-history frames (the units experiment in field-findings already flagged D1-D3 as self-drifting).
- **`2180`** off 14 (`55/56`) is a counter; the `03DE` pairs look like a raw ADC / voltage reading.
- **Identifier / history tables, not coding:** `21B0`, `21C3`, `21CA` (="2530" ASCII), `21CD` and `21CF` hold stored fault / freeze-frame records (dates `07 0A`, `07 0D`, mileage-like `C6 98`), not settings. The `21D5` ASCII tail off 89-96 = "YSB00005" is a calibration / part id, not a setting.

## Note on A0 / A1
`21A0` (`A1 00 FF FF 00 01 01 FF FF FF 00`) and `21A1` (`02 13 04 02 FF.. 00`) are short and stable
with small values, so they were considered as an alternative config home, but they lack the `55 AA`
signature and `21A1` off 3 = `0x13` (19) matches no setting's value domain. They are more likely a
variant / option identifier block than dealer-codable settings; left as low-priority alternates to the
D4/D5 candidates.
