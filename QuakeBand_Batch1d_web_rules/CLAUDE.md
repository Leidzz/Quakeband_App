# QuakeBand (QB): web dashboard and Firestore rules

Dashboard for the **head responder** of BFP Daet. Vanilla JS ES modules, Firebase JS SDK 10.12.2, Bootstrap. It shares one Firestore database (project `quakeband`) with the Android app and the watch firmware.

- **`DATA_CONTRACT.md`** (v5) is the data contract. Names, types and units must match it in the dashboard, the app and `firestore.rules`.
- **`firestore.rules`** is the only rules file. It is published by hand in the Firebase Console; say so whenever you change it.
- Android app folder: `C:\Users\ACER\Downloads\QuakeBand_Batch4a_app\QuickBand` (see its `CLAUDE.md` for every decision).
- Run with a local server (VS Code Live Server or `npx serve .`), not by opening the file directly.
- Decisions: no quadrants and no area picking. One team (BFP Special Rescue Force) is assigned per incident. Stages are uppercase `DETECTED/LOCATED/ATTENDED/RESCUED`; the dashboard normalises old lowercase data. Photo proof is required for ATTENDED and RESCUED.
- `DATABASE_SCHEMA.md` is outdated. Use `DATA_CONTRACT.md`.
- The Firebase web config in `js/firebase.js` is public by design. Rules protect the data. Never add service account keys here.
