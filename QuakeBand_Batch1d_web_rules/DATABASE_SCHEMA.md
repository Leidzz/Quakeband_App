# QuakeBand — Firestore schema (current state and recommended target)

Based on the Firebase console screenshots and the dashboard code. The mobile app code was not available, so every change marked **(mobile)** needs a matching change in the app.

## 1. What the database looks like today

| Collection | Doc ID | Fields seen |
|---|---|---|
| `incidents` | auto UUID, or `QB-TEST2345` | civilian shape: `barangay, createdAt, deviceId, incidentType, landmark, lat, lng, notes, peopleCount ("2"), photos[], quadrant_id, reporterUid, status ("DETECTED"), updatedAt`; beacon shape: `location_id, description, source_type, date_reported, status ("reported"), …` |
| `incidents/{id}/statusHistory` | auto | `status, changed_by, event_time, synced_at` |
| `rescueAssignments` | auto | `assigned_by, assigned_time, incident_id, responder_id, status` (older docs have no `squad_id`) |
| `responders` | auth uid | `active, created_at, first_name, last_name, responder_code, role, squad_id` |
| `squads` | `SQ-01` | `squad_label, station_id` |
| `stations` | `ST-01` | `address, contact_number, station_name` |
| `locations` | `LOC-01` | `barangay, location_name, type` |
| `quadrants` | `A–D` | `area_description, quadrant_label` (**being removed**) |
| `users` | `U-001` and auth uids | `barangay, contact_number, emergency_contact_name, emergency_contact_number, first_name, last_name` |
| `devices` | MAC address | `battery_status (88), device_code, registered_date ("2026-09-30" string), user_id` |
| `deviceCodes` | `A1B2C3` | `barangay, device_mac, display_name, user_id` |

## 2. Problems found

1. **Two incident shapes in one collection.** Civilian reports use camelCase (`createdAt`, `incidentType`); beacon incidents use snake_case (`date_reported`, `description`). The dashboard has to translate between them.
2. **Status casing differs** (`DETECTED` vs `reported`, `RESCUED` vs `rescued`). This is a likely source of "status not changing" bugs.
3. **Photos are stored inside the incident document.** *(Corrected after reading the rules: they are capped at 3 photos of 200 KB each, so about 600 KB, which stays under Firestore's 1 MiB limit. Moving to Firebase Storage is optional, not urgent.)*
4. **`peopleCount` is a string bucket** (`"1"`, `"2"`, `"3+"`) enforced by the rules, so it should stay a string. `registered_date` is a text string rather than a Timestamp.
5. **Incident category differs by source.** The Android app sends `Trapped / Collapse / Injured / Missing`; the older web/mobile reports send `person_trapped / structural_collapse / injury_assistance / other_earthquake`. The dashboard now understands both.
6. **Civilian reports have no `location_id`.** They only have free-text `barangay` and `landmark`, so the dashboard showed "Unknown location".
7. **The UI shows the UUID as the report code.** There is no short human-readable code.
8. **`users` mixes seed data (`U-001`) with auth-uid documents.** `devices`, `deviceCodes` and `users` repeat the same links (`user_id`, `device_mac`, `display_name`, `barangay`).
9. **Quadrants** are no longer used.
10. **Test data:** a `rescueAssignments` document where `assigned_by == responder_id` (a head responder assigned themselves); `deviceId: ""` instead of `null`; `lat/lng` are null.
11. **Personal data** (emergency contacts, phone numbers) sits in `users`; the security rules must restrict who can read it.

## 3. Recommended target schema

Rules: one naming style (**snake_case**), IDs equal to the Firebase Auth uid wherever a document belongs to a person, `Timestamp` for every date, lowercase enum values, `null` instead of empty strings.

### `incidents/{incidentId}` — one shape for civilian and beacon reports
```
report_code:        "QB-0001"                 // short code shown in the UI
source_type:        "civilian_report" | "beacon"
status:             "reported" | "located" | "attended" | "rescued"
category:           "person_trapped" | "structural_collapse" | "injury_assistance" | "missing_person"
people_count:       "1" | "2" | "3+"        // bucket, as enforced by the rules
barangay:           string
landmark:           string | null
location_id:        string | null             // optional link to locations/
geo:                GeoPoint | null
notes:              string | null
photos:             bytes[]                   // max 3, 200 KB each (keep, or move to Storage later)
reporter_uid:       string | null             // auth uid of the civilian
device_id:          string | null             // devices/{id} for beacon reports
created_at:         Timestamp
updated_at:         Timestamp
status_updated_by:  string | null             // responder uid
status_updated_at:  Timestamp | null
status_event_time:  Timestamp | null
```
`incidents/{id}/statusHistory/{autoId}`: `status, changed_by, event_time, synced_at` (unchanged).

### `rescueAssignments/{autoId}`
```
incident_id, responder_id, squad_id, assigned_by   // all strings, all required
assigned_time: Timestamp
status: "assigned" | "accepted" | "en_route" | "on_scene" | "completed" | "cancelled"
completed_at: Timestamp | null
```
Head responders must never appear as `responder_id` (the dashboard now enforces this).

### `responders/{authUid}`
`first_name, last_name, responder_code ("BFP-0004"), role ("responder" | "head_responder"), squad_id (string | null), active (bool), created_at`

### `squads/{id}` and `stations/{id}` — keep as they are
`squads`: `squad_label, station_id` · `stations`: `station_name, address, contact_number`

### `residents/{authUid}` (rename of `users`)
`first_name, last_name, barangay, contact_number, emergency_contact_name, emergency_contact_number, created_at`. Remove the `U-001` seed document.

### `devices/{deviceId}` (use the MAC without colons, e.g. `A1B2C3D4E5F6`)
```
mac_address:    "A1:B2:C3:D4:E5:F6"
owner_uid:      string | null
battery_percent: number
registered_at:  Timestamp
last_seen_at:   Timestamp | null
```

### `deviceCodes/{code}` — pairing lookup only
`device_id, expires_at, claimed (bool)`. Drop `display_name`, `barangay` and `user_id`, which duplicate `residents` and `devices`.

### `locations/{id}` — optional
`location_name, barangay, type`. Keep it only if you want a pick-list; civilian reports work fine with `barangay` + `landmark`.

### Remove
`quadrants` collection and the `quadrant_id` field on incidents.

## 4. Suggested migration order

1. **Done in the dashboard:** all quadrant UI and queries removed. The dashboard still reads both incident shapes, so nothing breaks.
2. **In the Firebase console (safe now):** delete the `quadrants` collection and the `quadrant_id` field on the 4 incidents. Delete the test `rescueAssignments` document where `assigned_by == responder_id`.
3. **(mobile)** Update the app to write the new `incidents` shape: lowercase `status`, `category` enum, numeric `people_count`, `created_at`/`updated_at`, photos uploaded to Storage.
4. **One-time script** to convert the 4 existing incidents to the new shape, then remove the compatibility code in `startIncidentListener()`.
5. Merge `users` into `residents`, and merge `deviceCodes` / `devices` as described above.
6. **Security rules** matching this schema (civilians can create their own incident with `status == "reported"`; only head responders can change `status`; `residents` readable by the owner and head responders only). Send the current rules and I will write the matching set.


## 5. Corrections after reading the Firestore rules

- **There are three incident shapes, not two:** Android reports (UUID id, camelCase, `DETECTED` / `LOCATED` / `ATTENDED` / `RESCUED`), older reports (`QB-XXXXXXXX` id, snake_case, lowercase status) and responder-created beacon incidents. The rules accept each shape separately.
- **The rules lock the Android app to its current format.** `validReport()` lists the exact allowed fields, `incidentType in [Trapped, Collapse, Injured, Missing]`, `peopleCount in ['1','2','3+']` and `status == 'DETECTED'`. Changing the incident shape means changing the app **and** the rules at the same time. Until then, the dashboard's translation layer is the right place to hide the differences.
- **Android responders must attach a photo (`statusProofs`) to mark Attended or Rescued.** The head responder can currently skip this only for lowercase incidents.
- **Devices:** the rules read `linkedUserId`, but the test device in the console has `user_id`. A report with that device's `deviceId` would be rejected. Use one name (`linkedUserId`) in both places.
- **`incidentReporters` and `beaconLogs`** exist in the rules but not in the console yet (probably still empty).

## 6. How to apply this safely

1. Deploy the updated dashboard (quadrants removed).
2. Publish the rules patch from the chat (removes quadrant rules, lets the head responder correct Android incidents).
3. Delete the `quadrants` collection and the `quadrant_id` fields, and the test assignment.
4. Fix the device field name (`user_id` → `linkedUserId`) on the test device.
5. Only then plan any change to the incident format together with the Android app and rules.
