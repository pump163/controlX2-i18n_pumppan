# ControlX2 (pumppan customized build)

An Android client for Tandem t:slim X2 / Mobi insulin pumps, with a phone app and a Wear OS watch app; built on top of the upstream [ControlX2](https://github.com/jwoglom/controlX2) with Simplified Chinese localization and personal modifications.

> **⚠️ Experimental use warning**
> This app is for experimental and research use only and can affect insulin currently being delivered by your pump. No warranty, express or implied, is provided; you assume all risk for any malfunctions, defects, or insulin delivery actions. This app is not affiliated with or supported by Tandem, Dexcom, or any other manufacturer, has not been officially approved, and cannot replace the manufacturer's official app or medical advice.

---

## Project baseline

| Item | Details |
| --- | --- |
| Upstream project | jwoglom/controlX2 (forked from its `dev` branch) |
| Protocol library | PumpX2 1.9.3 (`pumpx2-android` / `pumpx2-messages` / `pumpx2-shared`) |
| Platform | Android phone + Wear OS watch (Kotlin, Jetpack Compose) |
| Modules | `mobile` (phone), `wear` (watch), `shared` (common utilities / serializers), `pumpcomm` (pump communication link), `clientcomm` (inter-device messaging), `db` (local history database) |
| Languages | Simplified Chinese, English (bilingual) |
| Package name | `com.jwoglom.controlx2` |

---

## Feature overview

### Redesigned bolus

- **Standard bolus**: immediate delivery; the dose upper limit is validated against pump-side safety limits through a single source of truth.
- **Bolus wizard (calculator)**: computes a suggested dose from carbs, glucose / SGV, IOB / COB, and pump configuration.
- **Scheduled bolus**: chained multi-dose scheduled delivery, with per-dose due reminders and notifications.
- **Preset bolus**: standard and scheduled doses can be saved as presets for quick recall.
- Bolus cancellation is supported; dose confirmation and safety validation are constrained to pump-side limits.

### CGM and glucose

- CGM glucose curve (with high / low glucose alert lines, time-range switching, and a full-screen view).
- Dexcom G7 / G6 session status, start / stop, and session code entry.
- Dedicated CGM calibration entry; history logs are back-filled through the local database and overlaid on the chart.

### Notifications and history feed

- Notification page bug fixes; added the X2 pump bolus delivery feed.
- Notifications are tiered by purpose: persistent status notification, clinical alerts, scheduled reminders, dose confirmation, and post-event reminders.

### Pump status and control

- View connection status, battery, cartridge remaining, IOB, basal rate, current mode, and Control-IQ status.
- Connection / pairing / status-read link bug fixes, with optimizations for the t:slim X2.
- **Capability gating**: on X2, everything is read-only except bolus and one CGM calibration path. Control items such as temp basal, profiles, suspend / resume, and mode switching are gated open only for the Mobi model and have not been verified on a real device here.

### Query and link layer

- Query logic moved to **event-driven with polling fallback**; query cadence and policy are configured via external JSON, with code-level defaults as a fallback.
- Bluetooth connection logic was corrected based on packet captures; the data link, reconnection, and throttling strategies were optimized.

### UI and settings

- Standard i18n localization (currently Simplified Chinese and English only).
- Some home-screen cards can be hidden / shown from the settings page.
- Settings and the overall UI have been cleaned up and optimized.

---

## Verification scope and known limitations

- **Real device**: only one t:slim X2 pump; most features have been run through on that real device.
- **Unverified models**: no Tandem Mobi real device and no Wear OS watch real device; related features were verified only in the emulator.
- **Environment**: access to Google and other services is restricted in mainland China; there is no communication channel or external user feedback.
- Features not confirmed on a real device are based on emulator results; verify the actual pump behavior before use.

---

## Not yet implemented / planned

- **TIR (Time in Range)**: currently an empty placeholder only; multi-day summaries, AGP, GRI, LBGI, and other core features are not implemented yet.
- **CGM chart**: some history-graph capabilities planned upstream are not yet completed; planned to be finished together with the TIR work.
- **UI polish**: continue refining the UI, especially the watch and Mobi sides that cannot be verified on real hardware.
- Others to be added later.

---

## Building from source

Run from the repository root (requires Android Studio / Android SDK and JDK 17+):

```bash
# Phone release
./gradlew :mobile:assembleRelease

# Watch release
./gradlew :wear:assembleRelease

# JVM unit tests
./gradlew testDebugUnitTest
```

The outputs are the phone and watch release APKs respectively. The in-repo debug signing key is used by default, matching the signing configuration of the installed builds.

---

## Disclaimer

This app is an independent third-party client with no affiliation or cooperation with insulin pump or CGM manufacturers. All dose, basal, and mode operations can directly affect insulin delivery in the body; use it only with diabetes-management knowledge and medical guidance. The app does not provide medical advice and does not replace a doctor's orders, the manufacturer's official app, or proper clinical care. In case of hypoglycemia, hyperglycemia, or delivery abnormalities, defer to the pump and medical personnel.

---

## Acknowledgements

- Thanks to jwoglom, developer of PumpX2 and ControlX2 — I don't know why you stopped; wish you health and happiness.
- Thanks to the various AI large language models: the author has no programming background and completed this work relying on AI tools; it still feels incredible to me.

---

## Screenshots

> To be added (phone / watch UI screenshots).
