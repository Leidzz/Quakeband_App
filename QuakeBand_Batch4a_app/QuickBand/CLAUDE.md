# QuakeBand (QB): Android app

QuakeBand is an IoT earthquake-alert system for **BFP Daet** (beneficiary). Three parts share **one Firestore database** (Firebase project id `quakeband`):

1. **Watch firmware** (Seeed XIAO nRF52840, `.ino`, not in this folder)
2. **Web dashboard** for the head responder: `C:\Users\ACER\Downloads\QuakeBand_Batch1d_web_rules`
3. **This Android app** (Kotlin, Jetpack Compose, Hilt): civilians report incidents; responders handle them

## Source of truth

- **`docs/DATA_CONTRACT.md`** is the data contract (v5). Collection names, field names, types and units must match it exactly across app, dashboard, firmware and `firestore.rules`. If code disagrees with the contract, change the code. Read it before touching any Firestore read or write.
- **Firestore rules** live in the dashboard folder: `..\..\QuakeBand_Batch1d_web_rules\firestore.rules`. They are published by hand in the Firebase Console. If you change what the app writes, update the rules and say that they must be re-published.
- `firestore.civilian-access.rules` in this folder is **obsolete**. Do not use or edit it.
- Never invent features. When something is missing or ambiguous, ask instead of guessing.

## Decisions already made (do not reopen)

- **No quadrants and no barangay picker.** The location is what the civilian reported: GPS, landmark or street, and barangay typed as free text.
- **BFP Daet has one rescue team** ("BFP Special Rescue Force"). The head responder assigns the team to an incident from the dashboard (`assignedSquad`). A responder claims it with **I'm responding** (`respondingUid`, `respondingAt`). Only the assigned team may claim or update (enforced by the rules).
- **Mobile is for `responder` role only.** `head_responder` and admin use the web dashboard and are refused at login.
- **Lifecycle:** `DETECTED` → `LOCATED` → `ATTENDED` → `RESCUED` (uppercase). Civilian screens show `DETECTED` as **"Reported"**; responder and beacon screens show "Detected".
- **False alarm (contract v6, 2026-11-17):** an open **beacon** incident can be closed as `FALSE_ALARM` (responder of the assigned team after a confirmation, or the head responder), no photo, optional `falseAlarmReason`. It goes to History; only the head responder can reopen it. Civilian reports cannot be false alarms.
- **Photo proof is required** for ATTENDED and RESCUED (`incidents/{id}/statusProofs`). Every status change also writes `statusHistory`.
- **Civilians without a watch:** no account. Anonymous sign-in, plus an optional name and contact number (`users/{uid}`). There is no Create Account screen.
- **Watch owners:** sign in with the account the head responder created, then link the watch with its 6-character pair code (last 6 hex of `QB-<16 hex>`).
- **Beacon incident id:** `BCN-<16 hex>-<yyyyMMdd>` (Asia/Manila).
- **"Missing"** is a valid civilian report type (requested by the adviser).
- **Offline first.** Civilians and responders stay signed in offline. Writes queue in the Firestore cache and sync when the app is open with a signal. Tell the user honestly that nothing syncs while the app is closed.

## Code layout

```
app/src/main/java/com/example/quickband/
  data/        repositories (auth, incident, ble, user, local prefs)
  navigation/  AppDestinations.kt, NavGraph.kt
  ui/screen/   Compose screens + ViewModels
  ui/screen/QbComponents.kt   shared dark-theme components (use these)
  ui/theme/    dark palette (QbBg, QbSurface, QbRed, QbRedText, ...)
```

- The package is still `com.example.quickband` because the Firebase app is registered with it. The product name is **QuakeBand**, never "QuickBand", in all user-facing text.
- **UI:** dark theme only. Build screens from `QbComponents.kt` (QbPage, QbTopBar, QbLogoBar, QbButton, QbCard, QbStatusPill, QbField, QbSegmented, QbResult, QbSosStrip, CivilianNav, ResponderNav). Do not hardcode light colors. Touch targets are at least 48 dp.
- Navigation: the responder landing screen is Team incidents (`RESPONDER_HOME`). The old Responder home screen was removed.
- Files use **CRLF** line endings. Keep them.

## Build and run

- Windows, Android Studio. Build: `.\gradlew.bat assembleDebug`. Install and run from Android Studio.
- `gradle.properties` uses in-process Kotlin compilation and a 3 GB heap (the Kotlin daemon used to crash). Do not set `org.gradle.java.home`.
- `local.properties` holds `sdk.dir` and `QUAKEBAND_MAPS_KEY`. It is git-ignored. **Never print, copy or commit its contents.**
- After a change, build. If it fails, fix the **first** error and build again.

## Security

- Never hardcode secrets. Never commit `local.properties`, `serviceAccountKey.json` or any admin key.
- The Maps key must stay restricted to package `com.example.quickband` + the debug SHA-1, and to the Maps SDK for Android.
- Firestore rules must stay least-privilege per role. Flag any exposed key you see.

## How to report work

- Keep explanations short. The user writes in Taglish (English mixed with Filipino); reply the same way.
- After each change, list which files changed and give a short checklist of what to test on a real phone (and on the watch, when firmware is involved).

## Roadmap (next)

- **Batch 4b:** Find beacon (radar) and Guide me (signal strength and vibration only, no direction).
- **Phase 4, firmware:** port the display to the 1.69" ST7789V2 touch LCD (CST816T touch at I2C 0x15), manual SOS by 3 s hold with a cancel window, low-power standby. Pins come from the circuit SVG v7 (ADXL345 0x53, MAX30102 0x57, DS3231 0x68, motor D0, button D3).
- Later: remove the legacy `rescueAssignments` rules block once every phone runs the new app.
