# Features: exercise reps/sets and intro/placement guide

Both branches change **app and backend only**. Nothing in `firmware/` was touched.

## feature/exercise-reps-sets
- A Bicep Curl session is now **2 sets** with a **rest between sets** (rest timer, then continue).
- Reps are counted and saved **per set**; the device stays calibrated across both sets.
- Between sets the patient can continue or **end and save** (recorded reps are never thrown away).
- Session history and detail show totals and a per-set breakdown (e.g. "Set 1: 8 reps · Set 2: 7 reps").
- Local database upgraded (v4) to store sets, with a migration for existing sessions (old sessions = 1 set).
- Supabase: new migration `20261126000000_exercise_sets.sql` adds `set_index`, `sets_planned`, `sets_completed`.
  **Run it before installing an app build that records sets.**
- New tests for set progress, the DAO and the migration.

## feature/ExerciseIntroAndPlacementGuide
- Setup screen shows a short exercise summary (sets, reps per set, minutes).
- **Placement guide**: swipeable pages showing where to put the EMG sensor, IMU and strap.
- **Curl tutorial** step (up/down illustrations) before the reference curl.
- Back button follows the guide: previous page, back to setup, or confirm leave.
- Vector drawables and source SVGs added (`Android_app/art`).
- New tests for the guide steps and back behaviour.

## Merge notes
- Merged after `feature/session-history-sync`.
- Conflicts fixed in the exercise flow screen/view model, session history list and Supabase README. Both sets of changes were kept.
- Also fixed a compile error already on `main` (`restoreState` shadowed in `AppNavHost.kt`) and one test helper in `SessionSyncTest.kt`.
