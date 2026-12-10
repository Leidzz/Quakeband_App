# QuakeBand Data Contract (v8, 2026-12-09)

One contract for the firmware, the Android app, the web dashboard and `firestore.rules`.
If any of them disagrees with this file, that code is wrong. This replaces `DATABASE_SCHEMA.md`.

## Decisions locked on 2026-11-13

| Topic | Decision |
|---|---|
| Team and location (revised 2026-11-14, v5) | BFP Daet has one rescue team (Special Rescue Force). The head responder **assigns the team to an incident** from the incident detail. The team decides in the field who goes. A responder claims an incident ("I'm responding"). A beacon incident is assigned automatically to the team of the responder who detected it. **No quadrants and no barangay picking**: the incident's location is where it was reported (GPS, landmark, barangay text typed by the civilian, or the watch reading). The dashboard lists incidents newest first. Note: proposal Objective 7 still mentions quadrants. |
| Display | 1.69" ST7789V2 touch LCD (circuit SVG v7). The OLED in the proposal cost table is outdated. |
| Proposal | Used for the system flow. The circuit SVG decides hardware. |
| Photo proof | Kept. A responder must attach a photo to mark ATTENDED or RESCUED. |
| "Missing" category | Kept as a civilian report type. |
| BLE mode | Legacy 1M advertising (works on any rescuer phone). Coded PHY is not used for now. |
| Incident format | The Android format (camelCase, uppercase stages) is the only format for new incidents. |
| Civilians without a watch (2026-11-14) | No account. Anonymous sign-in plus an optional name and contact number, as in the Figma prototype. The Create Account screen is removed. |
| Watch owners (2026-11-14) | Sign in with the account the head responder created, then link the watch with its 6-character pair code. |
| Responder app (2026-11-14) | No separate responder home: Team incidents (every incident assigned to the responder's team, newest first) is the landing tab. The compass is replaced by Guide me (signal strength and vibration only, no direction). |
| App look (2026-11-14) | Dark theme, red from the logo. Mockup: "QuakeBand app redesign" canvas. |

## 1. BLE advertisement (firmware to Rescuer App)

Unchanged from the current firmware (protocol version 2). Manufacturer data, company ID `0xFFFF`:

| Byte (after company ID) | Field | Values |
|---|---|---|
| 0-1 | magic | `'Q' 'B'` |
| 2 | version | `2` |
| 3 | reason | `0` standby, `1` manual, `2` fall, `3` quake |
| 4 | heart rate | bpm, `0` = no reading |
| 5 | battery | `0-100` percent, `255` = unknown |
| 6 | sequence | increments every publish |
| 7-14 | chip ID | 8 bytes, little endian |
| 15 | SpO2 (v9, optional) | blood oxygen percent, `0` = no reading. Older firmware sends 15 bytes without it. |

- Watch ID = `QB-` + 16 uppercase hex digits (chip ID, most significant byte first). Same string as the advertised name.
- Pairing code = the last 6 hex digits of the Watch ID.
- The app creates a beacon incident only when `reason` is 1, 2 or 3.

Mapping into Firestore: `reason` 1/2/3 becomes `triggerReason` `MANUAL`/`FALL`/`QUAKE`; heart rate `0` becomes `null`; battery `255` becomes `null`.

SpO2 (v9) is shown live on the owner's Home screen next to the battery. Values outside 50-100 are ignored. It is not saved to Firestore. Firmware: make `md` 18 bytes and set `md[17] = spo2;` (index 17 counts the two company-ID bytes).

## 2. Collections

### `incidents/{id}`

Lifecycle for both sources: `DETECTED` -> `LOCATED` -> `ATTENDED` -> `RESCUED` (uppercase strings).

**False alarm (v6, beacon incidents only).** An open beacon incident (`DETECTED`, `LOCATED` or `ATTENDED`) can be
closed as `FALSE_ALARM` by a responder of the assigned team (app, after a confirmation, no photo) or by the head
responder (dashboard). `FALSE_ALARM` is final like `RESCUED` (it moves to History), except that the head responder
may set it back to `DETECTED`, `LOCATED` or `ATTENDED` if it was a mistake. The optional reason is stored in
`falseAlarmReason` and in the `statusHistory` entry. Civilian reports cannot be closed as a false alarm.

**Civilian report** (ID = UUID v4, created by the civilian in the app)

| Field | Type | Notes |
|---|---|---|
| `reporterUid` | string | auth UID of the civilian |
| `deviceId` | string | Watch ID linked to the reporter, or `""` |
| `status` | string | `DETECTED` on create |
| `incidentType` | string | `Trapped`, `Collapse`, `Injured`, `Missing` |
| `peopleCount` | string | `1`, `2`, `3+` |
| `landmark` | string | max 500 chars, required when there are no coordinates |
| `barangay` | string | max 200 chars |
| `notes` | string | max 4000 chars |
| `lat`, `lng` | number or null | phone location, both or neither |
| `photos` | list of bytes | max 3, 200 KB each; the date and time are burned into the bottom-right corner (v8) |
| `photoTakenAt` | list of timestamps | v8, optional, same length and order as `photos`: phone time the photo was taken (camera, or the gallery photo's EXIF `DateTimeOriginal`), else the time it was picked; not later than server time + 10 min |
| `photoTimeSource` | list of strings | v8, optional, same length as `photos`: `camera`, `exif` or `picked` |
| `createdAt`, `updatedAt` | timestamp | server time |

**Beacon incident** (ID = `BCN-<16 hex>-<yyyyMMdd>`, created by the Rescuer App on first detection)

The date is the phone's local date (Asia/Manila). If that ID already holds a RESCUED incident, the app uses the suffix `-2` ... `-9`. A fixed ID means two responders who detect the same watch share one incident, even when both were offline.

| Field | Type | Notes |
|---|---|---|
| `sourceType` | string | always `beacon` |
| `deviceId` | string | Watch ID, must match the ID in the document name |
| `status` | string | `DETECTED` on create |
| `triggerReason` | string | `MANUAL`, `FALL`, `QUAKE` |
| `detectedBy` | string | responder UID who first detected it |
| `detectedAt` | timestamp | phone time of first detection |
| `lastDetectedBy` | string | responder UID of the latest reading |
| `lastDetectedAt` | timestamp | phone time of the latest reading |
| `rssi` | int | dBm, -127 to 20, latest reading |
| `heartRate` | int or null | bpm 1-255, supplementary info only |
| `batteryPercent` | int or null | 0-100 |
| `createdAt`, `updatedAt` | timestamp | server time |

How to tell the two apart: a beacon incident has `sourceType == "beacon"`; a civilian report has `reporterUid`.

**Shared fields** (both sources; set as the response goes on)

| Field | Type | Notes |
|---|---|---|
| `assignedSquad` | string or null | squad (team) id assigned by the head responder; for a beacon incident, the detecting responder's squad |
| `assignedAt`, `assignedBy` | timestamp, string | server time and UID of that assignment |
| `respondingUid` | string or null | responder who pressed "I'm responding"; this is the "assigned responder" of Objective 3 |
| `respondingAt` | timestamp or null | server time of that claim |
| `status` | string | next stage |
| `updatedAt` | timestamp | server time of the change |
| `statusProofId` | string | ID of the photo proof, for ATTENDED and RESCUED |
| `status_updated_by` | string | responder UID |
| `status_updated_at` | timestamp | server time |
| `status_event_time` | timestamp | phone time when the responder acted (matters offline) |
| `falseAlarmReason` | string | beacon only, optional, max 300 chars: why it was closed as `FALSE_ALARM` (v6) |

These three snake_case names are kept as they are because the dashboard and old data already use them.

### `incidents/{id}/statusProofs/{proofId}`
`photo` (bytes, max 200 KB, date and time burned in since v8), `stage` (`ATTENDED` or `RESCUED`), `responderUid`, `createdAt` (server time), and (v8, optional) `takenAt` (timestamp: phone time the photo was taken or picked, same rule as `photoTakenAt`) and `takenAtSource` (`camera`, `exif` or `picked`).

### `incidents/{id}/statusHistory/{autoId}`
One document per status change. `status` (uppercase stage, or `FALSE_ALARM`), `changed_by` (UID), `event_time` (phone time), `synced_at` (server time), and optionally `reason` (string, max 300, only with `FALSE_ALARM`). Both the app and the dashboard must write one on every change. The Activity Feed and Reports read these.

### `devices/{watchId}`
| Field | Type | Written by |
|---|---|---|
| `linkedUserId` | string | head responder (dashboard) |
| `linkedAt` | timestamp | head responder |
| `pairingCode` | string | head responder, last 6 hex of the Watch ID |
| `batteryPercent` | int or null | Rescuer App after a scan, or (v7) the owner's app when it hears its own watch |
| `lastSeen` | timestamp | Rescuer App after a scan, or (v7) the owner's app when it hears its own watch |

**Live battery (v7).** Firmware 2.2.1 advertises in standby every 1 s (reason `0`), so the owner's app reads the battery while its Home screen is open and Bluetooth is on. It saves `batteryPercent` and `lastSeen` on a change, and at most every 5 minutes otherwise. The app shows "live" while it hears the watch, otherwise "as of <time>", or "Battery unknown" when no phone has seen the watch yet. Responders see standby watches as grey dots and never create incidents from them.

### `users/{uid}` (civilians)
Created by the head responder (watch owners): `role` (`civilian`), `displayName`, `email`, `createdAt`, `first_name`, `last_name`, `barangay`, `contact_number`, `emergency_contact_name`, `emergency_contact_number`, `has_watch`, `active`, `updated_at`.

Created by the civilian (no watch, anonymous sign-in, on first report): `role` (`civilian`), `displayName` (optional name, may be empty, max 80), `email` (empty for anonymous), `createdAt`, and optionally `contact_number` (max 20). Only `displayName` and `contact_number` can be changed later by the civilian.

### `responders/{uid}`
`first_name`, `last_name`, `responder_code`, `role` (`responder` or `head_responder`), `squad_id`, `active`, `created_at`, `updated_at`.

### `fcmTokens/{uid}` (v8)
FCM push token of a responder's phone, so the team hears about a new assignment. `token` (string, max 4096), `platform` (`android`), `updatedAt` (server time). Written by the responder's app after sign-in and when FCM rotates the token; deleted on sign-out. Only the owner can get, write or delete it. The Cloud Function reads it with the Admin SDK.

**Assignment push (v8).** When `assignedSquad` is set or changed (or `assignedAt` changes) on an open incident, the Cloud Function `notifyTeamOnAssign` (`QuakeBand_Batch1d_web_rules/functions`) sends a data-only, high-priority FCM message `{type: "assignment", incidentId, uid, title, body}` to every active responder of that squad who has a token, except `assignedBy` and `detectedBy`. Dead tokens are deleted. The function needs the Blaze plan. Without it, the app falls back to a Firestore listener on the team's incidents that shows the same notification only while the app process is alive (open or recently in the background). Both use the incident id as the notification tag, so a phone never shows the same assignment twice.

**Dashboard notifications (v8).** The dashboard's bell reads the existing `incidents` listener: new beacon SOS, new civilian report, and status, claim, false-alarm or team changes made by someone else. Read state is kept per browser (`localStorage`), not in Firestore.

### Team assignment (replaces `rescueAssignments`)
No separate collection: the team is stored on the incident (`assignedSquad`, `assignedAt`, `assignedBy`). A responder's app lists the incidents whose `assignedSquad` equals the responder's `squad_id`.

### `squads/{id}`, `stations/{id}`, `locations/{id}`
Reference data, edited in the Firebase console only. `squads`: `squad_label`, `station_id`. `stations`: `station_name`, `address`, `contact_number`. `locations`: `location_name`, `barangay`, `type` (`barangay`), `municipality`; the 25 barangays of Daet are seeded by `seed_locations.js`, document ID = lower-case name with dashes (`lag-on`, `barangay-iv`). Only responders read `locations` (dashboard Reports filter); civilians type the barangay as text.

## 3. Who can do what

| Collection | Civilian | Responder | Head responder |
|---|---|---|---|
| `incidents` | create own report, read own | read all, create beacon incident, refresh reading, claim ("I'm responding") and advance one stage, close a beacon incident as `FALSE_ALARM`, only on incidents assigned to their own team | same, plus correct status without a photo, set or undo `FALSE_ALARM` on a beacon incident |
| `statusProofs`, `statusHistory` | none | read, create | read, create |
| `devices` | read own | read, update battery and last seen | register, link, delete |
| `users` | read and create own; edit own name and number (no watch) | read one at a time | list, create, edit, delete |
| `responders` | none | read | create, edit, delete |
| `fcmTokens` (v8) | none | own token only (write, delete) | none (does not use the app) |
| team on an incident | none | read; set automatically on a beacon incident it creates | assign or change the team on an open incident |
| reference data | none | read | read |

## 4. Removed

`quadrants` collection, `quadrant_id`, the `quadrant` and `area` incident fields (v5; old values are ignored), per-responder `rescueAssignments`, `areaAssignments` (briefly used in Batch 1), `deviceCodes`, `beaconLogs`, `incidentReporters`, the `QB-XXXXXXXX` lowercase incident format, and the device fields `battery_status`, `device_code`, `registered_date`, `user_id`. Old lowercase incidents can still be read and updated until they are deleted.

## 5. Code that does not follow this contract yet

| Component | Gap | Phase |
|---|---|---|
| App | Does not create a beacon incident when it detects an SOS beacon | 2 (done) |
| App | Ignores reason, heart rate and battery in the advertisement | 2 (done) |
| App | Does not write `statusHistory` or the `status_updated_*` fields | 2 (done) |
| App | Still reads `quadrant_id` and shows a hardcoded "Quadrant 2" chip | 2 (done) |
| App | UI still follows the old light design; Create Account, civilian Bluetooth/notification permissions and Responder home still present | Batch 2 (done: dark theme, Create Account and civilian permissions removed). Responder home removed in Batch 4a; Team incidents is the landing tab. "I'm responding" writes respondingUid/respondingAt; marking LOCATED with nobody responding claims in the same write. |
| App | No-watch "Before you report" screen (optional name and number) not built yet | Batch 2 (done) |
| Dashboard | Does not display beacon incidents in the new format (trigger, heart rate, signal, last detected) | Batch 1 (done) |
| Dashboard | Writes lowercase `status` into `statusHistory` | Batch 1 (done) |
| Dashboard | Assigns individual responders per incident; must assign the team and group incidents by area and quadrant | Batch 1b (done) |
| Dashboard | Does not show the reporter's photos, exact location, name and number, or the photo proof | Batch 1b (done) |
| App | Reads per-responder `rescueAssignments`; must show the incidents assigned to the team | Batch 1b (done; claim and quadrant buttons come with the responder UI) |
| App | Report form barangay stays free text (v5: no pick list) | done |
| Rules | `area`, `quadrant`, `respondingUid`, `assignedSquad` not in the rules yet | Batch 1b (done). Remove the legacy `rescueAssignments` block after every phone runs the new app. |
| All | Quadrant and barangay picking dropped (v5) | Batch 1d: dashboard, rules, app and mockup done |
| Firmware | Display code targets the SSD1306 OLED, not the ST7789V2 touch LCD | 4 |
| Firmware | Manual SOS is a 2 s hold with no cancel window (proposal: 3-5 s hold with a short cancel window); no low-power standby | 4 |
