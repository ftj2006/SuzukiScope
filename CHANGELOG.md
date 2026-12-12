# Changelog

Versions are published to the Play internal track as `versionName (versionCode)`.

## 1.6.74-alpha (139)
- Clearing codes from Android Auto now finishes and shows the result
- Faults are kept per car
- The last car stays on screen, marked not confirmed, until its VIN is read
- Critical readings show in a banner
- Switch layouts from the car's Actions screen
- Gauges show a dash until there's a reading
- Limits accept a decimal comma
- Recordings listed by time and car
- Back returns to the dashboard
- Steadier text row in the car, and a space setting for the clock

## 1.6.73-alpha (138)
- Saved layouts: keep a daily and a track dashboard, and switch between them
- New digital clock gauge (off by default)
- 0-100 is now timed when the pedal reaches the floor just after moving off, and a lost reply no longer cuts a run in two
- Spacer for text rows, to move what follows to the right; set its width for Android Auto
- Recorded runs and Drives can be folded, with more room for a drive's labels
- Reset to default is now in the layout menu

## 1.6.72-alpha (137)
- A text row now sits where you put it in the layout on the phone, not always above the gauges
- In full screen the exit button is smaller, appears when you tap the screen and fades away so it no longer covers a value
- The mileage shown for the car stays up to date after disconnecting

## 1.6.71-alpha (136)
- Shorter pauses when the adapter misses a reply: the app learns how quickly each module answers and stops waiting sooner, so the dials grey out less often
- If the car's VIN isn't read when connecting, the app tries again in the background, so drives, fuel and the odometer still record
- A quick reconnect to the same adapter keeps the car instead of losing it mid-drive
- Test data now shows values on the estimated gauges, including power and torque

## 1.6.70-alpha (135)
- The connect button shows the chosen connection (Wi-Fi, Bluetooth or test data) in a grey ring before you connect
- The connect button updates straight away when you switch connection

## 1.6.69-alpha (134)
- Built and published through the new automated release process
- Behind-the-scenes tidy-up; no visible changes from 1.6.68

## 1.6.68-alpha (133)
- Connect button shows Wi-Fi, Bluetooth or test data and its state; connection details are in the settings menu
- Warning line only appears when the connection has a problem
- Vehicle shown as a chip with a car icon; graphs and full screen buttons beside it
- Record and share back on the top row; divider above the gauges

## 1.6.67-alpha (132)
- Tidier dashboard header: one toolbar row, with graphs, share and full screen in a menu
- Connection status on one line; extra detail behind an info icon
- Vehicle details open in a pop-up
- Recording no longer pushes the toolbar buttons over each other

## 1.6.66-alpha (131)
- Odometer re-read about once a minute while connected, so it no longer lags the dashboard
- Refills and drives are stamped with the current odometer

## 1.6.65-alpha (130)
- Drives show fuel used and economy, estimated from air flow and calibrated against full tanks
- Drives flag distance that wasn't recorded
- Recorded runs graph by rpm or by speed; axis labels no longer cut off
- Explanations moved into info pop-ups

## 1.6.64-alpha (129)
- Older saved files are renamed and sorted into car folders once
- Runs and drives are rebuilt from older raw logs that were missed before

## 1.6.63-alpha (128)
- Faster updates with several modules: choose Fast, Normal or Slow priority per field (engine and G-meter fast by default)
- Smoother Wi-Fi adapter connections: the phone's Wi-Fi stays out of power saving while connected
- Runs and drives grouped by car, with older runs and drives rebuilt from saved raw logs once
- Import shared runs from other phones; outside temperature no longer slows other gauges

## 1.6.62-alpha (127)
- Recorded runs now live on the Drives page
- Older log files are sorted into car folders once, and runs are found in older raw logs

## 1.6.61-alpha (126)
- The power and torque gauge replaces the power gauge on the dashboard (only if it was still in its default place)

## 1.6.60-alpha (125)
- Power and torque gauge: twin arcs with peaks; tap it to see recorded runs
- Recorded runs: full-pedal runs saved automatically, dyno-style graph, 0-100 and 80-120 times (estimated)
- Share and import runs to compare with other cars
- Estimated torque field; power learning adapts to each car's boost
- New gearbox fields for automatics

## 1.6.59-alpha (124)
- Diagnostics pages now share one card style
- Output tests screen renamed to match its button
- New dashboard and diagnostics tab icons

## 1.6.58-alpha (123)
- Drive summaries: a new Drives tab and a notification after each drive
- Vehicle section shows last fuel, battery, trim, faults and peak power
- Test data is no longer selected when its option is off
- Engine ECU tools is always open

## 1.6.57-alpha (122)
- Part and software numbers now live in each module's row on Faults
- Scan all can read part numbers too
- Share can include part numbers

## 1.6.56-alpha (121)
- Faults: one list with Read and Clear on each module
- Engine codes read and clear without a full scan
- Scan all and Clear all run every module in turn
- Each module shows when it was last read

## 1.6.55-alpha (120)
- Temperature gauges show blue while cold
- Spoken Engine cold warning when pushing a cold engine
- Critical alerts: choose engine light, chime or spoken
- Alerts play through the car speakers; Test button in Settings
- Saved files are grouped in a folder per car
- Estimated power now reads about 9% higher

## 1.6.54-alpha (119)
- Total fuel trim added to the default text row
- Short and long term fuel trim are now in Parked gauges
- Reset to default now brings in outside temperature
- Fixed the cut-off + button when changing a row's width

## 1.6.53-alpha (118)
- New Power (estimated) gauge in kW, worked out from air flow
- It is on the default dashboard in place of mass air flow
- Power reduction now shows as Power loss

## 1.6.52-alpha (117)
- New default dashboard, plus Reset to default in Settings
- Diagnostics tabs: Faults, Vehicle and Fuel; fuel tracking is now a setting
- Tap a refill to enter the litres from the pump
- Update check says when a newer build is waiting on Play
- Optional knock event counter (estimated)
- Critical alerts no longer repeat when a reading hovers at the limit
- Automatics: no more P/N flicker
- Saved files now include part of the VIN

## 1.6.51-alpha (116)
- Refills are now detected, with the mileage, and kept for each vehicle. A notice shows what the last tank did (estimates from the fuel level sensor).
- New optional "Fuel in tank" gauge in litres, smoothed.
- After each refill the fuel history is saved as a CSV file you can share and check on a PC.

## 1.6.50-alpha (115)
- Automatic cars: the gear gauge now tells park (P) and neutral (N) apart.
- Automatic cars: new optional gauges for gearbox oil temperature (unconfirmed), converter slip, lever position and torque (estimated). Search "gearbox" in Configure fields.

## 1.6.49-alpha (114)
- Diagnostics: Module identity reads each module's part and software numbers
- Field tags are shorter when a module has one read (BCM instead of BCM1)

## 1.6.48-alpha (113)
- Gear gauge on automatics now shows the gear the gearbox reports, with R and P
- Smaller Peak label on gauges
- Gearbox snapshot in Engine ECU tools on automatics
- Automatic recordings with raw replies also log the gearbox table

## 1.6.47-alpha (112)
- Settings and Logs and tools merged into one tidier Settings card; Engine ECU tools fold away
- All settings actions use the same compact buttons; version shown with Update and What's new
- Search box simplified; list instructions moved behind an info button
- Add row under the last row (drop a gauge on it to start a row); empty rows can be removed

## 1.6.46-alpha (111)
- Parked gauges: only gauges in a row are shown and polled; picked fields wait in Parked (not shown)
- Remaining gauges moved to Parked gauges; the eye button is replaced by + (park) and x (step back)
- Drag fields between rows, Parked and All fields; dropping a new field on a gauge parks the old one
- Fresh installs start with the default gauges in rows

## 1.6.45-alpha (110)
- Diagnostics tab: scan all modules, code descriptions, per-module clear, scan history and share
- Output tests grouped with live RPM/coolant; injector power-balance test (warm engine)
- Configure fields: collapsible, draggable rows, smoother drag and swap, tag search
- Graphs gain scales and limit lines; chips and AA text tiles coloured by limits
- Fixes: Back on Output tests, tab kept on rotation, Material icons, Wi-Fi wording

## 1.6.44-alpha (109)
- Phone gauges match the Android Auto tiles: field name inside the dial above the value, Peak circle on every dial

## 1.6.43-alpha (108)
- Tachometer-style RPM dial (0-7 x1000) and amber/red zones on numbered dials from the warning and critical limits
- Gauge titles and units fixed in place with the value centred; larger Boost value, smaller Peak text
- Reference-style Boost dial, per-field update rate, injector outputs greyed until warm
- Tap the version label to see the changelog

## 1.6.42-alpha (107)
- Share icon on the gauge screen opens a Recordings list: tick one or several saved logs and share or delete them together

## 1.6.41-alpha (106)
- Boost (relative) now reads manifold pressure, so vacuum shows at idle and peaks no longer over-read
- Android Auto: boost gauge fills from the 0 mark (vacuum in blue)
- Settings: field names wrap so the icons stay on screen; record dot replaces the log icon; tags such as ENG1 show which table a field reads (amber = adds a read)
- Removed the unsupported OBD-II fuel trims and the OBD-II code; Brake, handbrake and clutch switch fields marked confirmed

## 1.6.40-alpha (105)
- Phone: with test data chosen, Connect just stops and starts the test data
- Graph button now shows a chart icon
- Vehicle section no longer lists engine starts and the latest stored fault

## 1.6.39-alpha (104)
- Android Auto: the text row is now a slim title line above the gauge row below it
- Saved short names now show on the phone gauges too
- Short-name box shows the default it falls back to

## 1.6.38-alpha (103)
- Android Auto: text row drawn as pill tiles; Actions on the right with clearer, colour-coded icons
- New Field settings page: short names for chips and Android Auto gauges, plus scale and limits
- Phone: text chips wrap and scroll with the gauges; full-screen gauges button
- Connection chip has its own line with Bluetooth/Wi-Fi icons
- Boost Peak shown as a small round badge with one decimal

## 1.6.37-alpha (102)
- Android Auto: the … button opens an Actions screen (Connect, Record, Clear codes); fixes a menu crash
- Text rows show as compact one-line chips on Android Auto and the phone
- Connection chip, live connect steps and cancel; no freeze while connecting
- Test data no longer starts by itself
- Boost gauge Peak moved clear of the scale numbers
- What's new on update, and a Changelog button in Settings

## 1.6.36-alpha (101)
- Boost gauge now matches a real analogue dial: fixed clock positions and a numbered scale all the way around
- Narrow info rows on the phone now show as plain text, matching Android Auto
- Fixed gauges that cross zero (lateral G, boost relative) showing half-filled blue when stopped
- Removed a duplicate fuel-trim line in the Vehicle/VIN details

## 1.6.35-alpha (100)
- Fixed test/simulated data silently flowing in the background while the app showed Disconnected
- Moved the Output tests button to its own row instead of scrolling off-screen

## 1.6.34-alpha (99)
- Fixed the Engine section's buttons getting squashed on narrower phones
- Expanded engine output tests to SZ Viewer's full decoded set (ignition advance, fuel pump, radiator fans A/B/C, OCV control, EVAP purge, wastegate, air bypass, HP fuel pump)

## 1.6.33-alpha (98)
- Added a compact text-only row option for Android Auto dashboard layouts
- Replaced the phone History tab with a toggle on the Dashboard to switch between gauges and graphs

## 1.6.32-alpha (97)
- Boost gauge now sweeps into vacuum like a real gauge, with a 0 mark
- Added engine output tests (MI lamp, injector cut) under diagnostics
- Added a Clear Codes action next to Record and Export
- Fuel trim values now shown above the gauges
- More accurate G-meter using true longitudinal acceleration

## 1.6.30-alpha (95)
- Make Android Auto reconnect using the last successful hardware interface, even after test data.
- Show a distinct test-data icon and offer Retry or Stay disconnected when startup reconnect fails.

## 1.6.29-alpha (94)
- Reduce the gap between Config field labels and unit/module/warning indicators.
- Refine Android Auto units, label negative relative boost as vacuum, and make module icons explain themselves when tapped.
- Refresh VIN-specific mileage on connection and make the G-meter easier to find in Config.

## 1.6.28-alpha (93)
- Show lateral G as a 2D G-meter on the phone and Android Auto: live dot, 3-second trail and per-direction max outline.
- Estimate longitudinal G from vehicle speed and log it with an unconfirmed ABS longitudinal-G candidate for validation.

## 1.6.27-alpha (92)
- Add an estimated ABS lateral-G gauge, marked as an estimate and available for logging.

## 1.6.26-alpha (91)
- Keep simulated test data idle when the app starts.
- Store vehicle names and ECU mileage separately by VIN and show the identity on the dashboard.

## 1.6.25-alpha (90)
- Added more tests and diags

## 1.6.24-alpha (89)
- Normalize displayed units and improve readability of field names in Config.
- Separate field actions and align units and module icons in Config rows.
- Add ABS/ESP to the read-only module table finder for investigating additional G-sensor data.

## 1.6.23-alpha (88)
- Check Google Play for updates on startup and show the matching release notes before updating.
- Retain 30 seconds of graph history, sampled at up to five readings per second.

## 1.6.22-alpha (87)
- Android Auto history graphs use gauge scales, adjusted tile spacing and a back button; phone graphs also use gauge scales.
- Power-reduction estimates retain a longer qualifying-sample trend and use the earlier booster-run reference for the identified vehicle.
- Add read-only module snapshots and change comparison for BCM, instrument cluster, power steering and combination switch.
- Update fuel-trim labels and add selected diagnostic fields from MotorData; unconfirmed additions remain disabled by default.

## 1.6.21-alpha (86)
- Tap a phone gauge to view its recent history in a full-screen landscape graph.
- Android Auto: try a larger history graph across two rows of tiles.
- Detect the transmission on connection and use the matching gear ratios, with an MT/AT gauge indicator.

## 1.6.20-alpha (85)
- Use compact eye and document icon toggles for dashboard display and log inclusion in Config.
- Distinguish accelerator-pedal position, actual throttle-plate position and ECU target throttle.

## 1.6.19-alpha (84)
- Distinguish accelerator-pedal position, actual throttle-plate position and ECU target throttle.
- Compact Config field rows and wrap long labels for easier identification.

## 1.6.18-alpha (83)
- Android Auto: toggle a gauge's recent history graph in the same tile.
- Bluetooth device selection and Config settings scroll correctly on smaller displays.
- Power-limit analysis documents the 24 Nov, 27 Nov and 1 Dec same-car runs and the learned-baseline limitation.

## 1.5.49 (59)
- Config tab: Debug, Protocol, Android Auto rows and field tests are in a collapsible Settings section, remembered across launches. The search box and column labels stay above the field list.

## 1.5.48 (58)
- Android Auto layout is configurable in Config. Each row has a size (X-Large/Large) and a width; drag gauges into numbered slots, and a row refuses gauges once full. Remaining rows fill from the middle outwards.
- Android Auto shows Connect only when disconnected, and Record only when connected or recording.
- Learned gauge scales only widen the built-in scale, with a minimum span; existing narrow scales are widened on start-up.
- Android Auto value text keeps a fixed size per gauge.
- Removing a gauge redraws Android Auto immediately.

## 1.5.47 (57)
- Android Auto: extra-large gauges in one section per row, short rows padded with blank tiles; scroll position kept on refresh.
- Phone Wi-Fi changes and reconnect attempts are recorded in the connection log.
- Fixed a crash when opening exports on phones without a folder picker.

## 1.5.46 (56)
- Adapter stability: 50 ms gap between polling cycles, late replies discarded after timeouts, broken links detected immediately, adaptive timing (`ATAT1`) removed.
- Bluetooth no longer fails on Android 12+ without `BLUETOOTH_SCAN`; legacy permissions added for Android 11 and older; message shown if the Nearby devices permission is denied.
- Gauges turn grey when their data stops updating.
- Fast/Slow refresh tiers removed; every field updates each cycle.
- Android Auto min/max labels moved inside the circular crop.
- Config: Share debug logs (connection logs and crash log) from the bug icon.
- Added [reference/SZ_VIEWER_BLOG_NOTES.md](reference/SZ_VIEWER_BLOG_NOTES.md).

## 1.5.45 (55)
- Batched standard OBD-II requests with the Suzuki `21 00` fallback when unsupported; Fast/Slow tiers; per-field back-off; PERF and poll-plan logging.
- Gauges: stable digit size, white digits unless warning/critical, scale ends at the arc, Peak value.
- Config: selected fields always listed, clearer counts.

## Earlier
See `git log`. Highlights:
- Extra-large Android Auto gauges for up to 3 fields; absolute and relative boost.
- Learned gauge ranges across drives; protocol selector; majority-bus protocol choice and stale adapter output cleared on connect.
- Android Auto: header hidden, Connect/Record as floating buttons over the grid, centred rows.
- Wi-Fi locked to the adapter network; Play release notes and the local release process.
- Tagged releases v1.1.0 to v1.5.29: K-Line keep-alive, auto-reconnect, history graphs, warning alerts, connection-log export, colour-coded limits.
