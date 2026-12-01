# Supabase setup (US 0.2)

Shared **development** project: Auth + PostgreSQL + private Storage.

## 1. Create the project (one team member, once)

1. Sign in at <https://supabase.com/dashboard> (GitHub login is fine) and create an organization, e.g. `COEN390-GETMS`.
2. **New project**: name `getms-dev`, generate and save a strong database password in the team password manager, pick the region closest to the team, Free plan.
3. Wait for provisioning to finish.

## 2. Give the team access

Dashboard > Organization settings > **Team** > invite each teammate by email (role **Developer**; **Owner** only for the project lead). This satisfies "accessible to authorized team members".

## 3. Authentication

Dashboard > **Authentication**:

- **Sign In / Providers**: keep **Email** enabled; disable providers you don't use.
- Minimum password length: 8 or more.
- **Confirm email**: turn OFF for development to ease testing (ON for any real demo).
- **URL Configuration**: leave the defaults for now (deep links are added in the login story, 4.1).

## 4. Database and Storage

Dashboard > **SQL Editor** > New query > paste [setup.sql](./setup.sql) > **Run**. It creates:

- `public.profiles` (auth user + role `patient`/`clinician`), RLS enabled, auto-filled on signup by a trigger. Users cannot change their own role.
- Private Storage bucket **`recordings`** (not public, 50 MB limit). Files must be uploaded under `<user_id>/...`; RLS lets users read, write and delete only their own folder.

Verify:

- Table Editor shows `profiles` with RLS enabled.
- Storage shows `recordings` marked **Private**.
- Authentication > Users > **Add user** creates a test user and a matching `profiles` row appears.
- Clinician accounts: see section 6.

### Apply every migration, in order

After `setup.sql`, run **every** file in [migrations/](./migrations) in the SQL Editor, in file-name order (the
timestamp prefix is the order). Every file is safe to re-run:

1. [20261116000000_clinician_patient_pairing.sql](./migrations/20261116000000_clinician_patient_pairing.sql) (section 6)
2. [20261117000000_auto_verify_clinicians.sql](./migrations/20261117000000_auto_verify_clinicians.sql) (section 6)
3. [20261118000000_exercise_sessions.sql](./migrations/20261118000000_exercise_sessions.sql) (section 7)
4. [20261118000001_recording_upload_upserts.sql](./migrations/20261118000001_recording_upload_upserts.sql) (section 5)
5. [20261126000000_exercise_sets.sql](./migrations/20261126000000_exercise_sets.sql) (section 7, "Sets")
6. [20261129000000_set_analysis.sql](./migrations/20261129000000_set_analysis.sql) (section 7, "Set analysis")
7. [20261130000000_session_recordings.sql](./migrations/20261130000000_session_recordings.sql) (section 7, "Raw recordings")
8. [20261201000000_healthy_arm_reference.sql](./migrations/20261201000000_healthy_arm_reference.sql) (section 7, "Healthy-arm reference")
9. [20261202000000_rehab_plans_and_onboarding.sql](./migrations/20261202000000_rehab_plans_and_onboarding.sql) (section 7, "Rehabilitation plans")

The app does not create or check any of this itself, so a skipped file only shows up as a feature failing at run
time. Without file 3 the app cannot upload or restore exercise sessions: History still shows what is on the phone,
but **Settings > Sync status** reports "Exercise history isn't set up on the server yet", sessions stay
"Saved on phone", and nothing comes back after a reinstall or a sign-in on another phone.

Check that the functions the app calls exist (expect four rows):

```sql
select p.proname
from pg_proc p join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public'
  and p.proname in ('get_my_account', 'save_exercise_session', 'get_exercise_sessions', 'get_assigned_patients_activity')
order by 1;
```

If they exist but the app still reports the server as not set up, the API has not picked up the new functions yet;
run `notify pgrst, 'reload schema';` and use **Sync now** in the app.

## 5. Connect the Android app

Dashboard > **Project Settings > API** (or **Connect**): copy the **Project URL** and the **anon / publishable key**.

Put them in `Android_app/local.properties` (git-ignored, never commit):

```
SUPABASE_URL=https://<project-ref>.supabase.co
SUPABASE_PUBLISHABLE_KEY=<publishable-key>
```

The Android build reads these values from `local.properties` and uses them for email/password
authentication. Rebuild the app after changing them. In Profile, users can create an account,
sign in, and sign out; the client restores saved sessions. If a saved session can't be refreshed when
the app starts (no network), the app stays signed in from the saved account and shows the data stored
on the phone; server features resume once the refresh succeeds, and logging out needs a connection.
If email confirmation is enabled,
confirm the address before signing in. The app does not handle confirmation deep links.
Recordings are saved offline and uploaded by WorkManager to
`recordings/<user_id>/<recording_id>.getms`. On existing projects, apply
[migrations/20261118000001_recording_upload_upserts.sql](./migrations/20261118000001_recording_upload_upserts.sql)
to install the owner-scoped Storage UPDATE policy required for idempotent retries.
Use this migration rather than rerunning the baseline setup, which replaces the clinician signup trigger function.
The archive includes session metadata, sensor packets and a completion footer;
uploading needs no server table. Which file belongs to which set of an exercise session is recorded
separately, with the session (section 7, "Raw recordings").
See [offline recording behavior and format](../Android_app/OFFLINE_RECORDINGS.md).

## 6. Clinician–patient pairing

In Dashboard > **SQL Editor**, run these two files in order. Both only add things and are safe to re-run:

1. [migrations/20261116000000_clinician_patient_pairing.sql](./migrations/20261116000000_clinician_patient_pairing.sql)
2. [migrations/20261117000000_auto_verify_clinicians.sql](./migrations/20261117000000_auto_verify_clinicians.sql)

They add:

- `clinician_invite_codes`: one reusable code per clinician. Regenerating replaces it.
- `patient_clinician_assignments`: relationship history with the statuses `pending`, `active`, `revoked`,
  `rejected` and `cancelled`. Rows are never deleted when someone disconnects.
- `profiles.clinician_verified_at`: set automatically when someone signs up as "Clinician".
- Schema `private`: helper functions and the code-guessing rate-limit log. The REST API does not expose it.
- RPC functions used by the app (`get_my_account`, `generate_clinician_code`, `lookup_clinician_code`,
  `confirm_clinician_connection`, `remove_patient`, ...). Every write goes through them.
- RLS: users can only read their own rows.
- Storage policy `recordings_select_assigned_clinician`: a clinician with an **active** assignment can read, but not
  write or delete, `recordings/<patient_id>/...`.

**Clinician accounts.** Choosing "Clinician" at sign-up creates a clinician account right away, with no
administrator step. Patient data stays protected by consent: a clinician sees a patient only after that patient
enters the clinician's code and confirms, and the patient can remove them at any time. An administrator can still
turn a clinician off. Their access and code stop working immediately:

```sql
update public.profiles set clinician_verified_at = null where email = 'doctor@example.com';
```

Set it back to `now()` to turn them on again.

**Reading recordings.** The clinician's raw EMG viewer downloads a file with the clinician's own token
(`GET /storage/v1/object/authenticated/recordings/<patient_id>/<recording_id>.getms`), so the policy above is checked
on every download and access ends with the assignment. It creates no signed URL. If signed URLs are ever used
instead: revoking access blocks new reads immediately, but a signed URL that was already issued stays valid until it
expires, so create them only at the moment of viewing, with `expiresIn` of 60 seconds or less, and never store them.

## 7. Exercise sessions (Bicep Curl history)

Run [migrations/20261118000000_exercise_sessions.sql](./migrations/20261118000000_exercise_sessions.sql) after the
two pairing migrations. It only adds things and is safe to re-run. It adds:

- `exercise_sessions`: one row per session (exercising arm, healthy reference arm, start/end, duration, rep and
  clean-rep counts, status `completed` / `incomplete` / `interrupted`, both arms' calibration values, recording quality).
- `exercise_reps`: one row per firmware Rep Event, `set_type` = `reference` (the healthy-arm curl) or `exercise`.
  Units follow `firmware/Reband/BLE_PROTOCOL.md`: `*_x10` are tenths (degrees, % MVC), `*_mv` millivolts.
- RLS: SELECT only, for the patient (`patient_id = auth.uid()`) or an actively assigned verified clinician
  (`private.clinician_can_view_patient`). Clients cannot insert, update or delete directly.
- `save_exercise_session(p_session, p_reps)`: the only write path. The patient id comes from the JWT, and an id that
  already exists is ignored, so uploads can be retried without duplicates or overwrites.
- `get_exercise_sessions(p_patient_id)`: the patient's own sessions, or the clinician's read-only view
  (`no_access` otherwise). `get_assigned_patients_activity()`: last completed session per active patient.

Removing a clinician (by either side) ends their access on the next read; the patient's sessions are not changed.

**How the app uses it.** The phone's Room database is what the patient sees; the server copy is what clinicians read
and what a reinstall or a new sign-in restores from. On every sign-in the app calls `get_exercise_sessions` and adds
the sessions and reps the phone is missing, then uploads finished sessions with `save_exercise_session`. Uploads that
fail are retried by a WorkManager job once the phone is online, also when the app is closed. History marks each
session "Synced" or "Saved on phone"; pulling down on History, or **Settings > Sync now**, repeats both steps and
shows the last error. Signing out removes only the copies that are already on the server.

**Sets.** Then run [migrations/20261126000000_exercise_sets.sql](./migrations/20261126000000_exercise_sets.sql)
(safe to re-run, no row is dropped). A session is now 2 sets with a rest in between, and the firmware restarts
`rep_index` at every START, so:

- `exercise_reps.set_index` (1-based, `1` for existing rows and for the reference curl) joins the primary key:
  `(session_id, set_type, set_index, rep_index)`.
- `exercise_sessions.sets_planned` / `sets_completed`. `rep_count` and `clean_rep_count` are totals across sets;
  existing sessions become one set, completed when the session was.
- `save_exercise_session` and `get_exercise_sessions` write and return these fields. Reps come back ordered by set,
  then rep.

Apply it **before** installing an app build that records sets. Without it the previous `save_exercise_session`
still answers `saved`, but it silently drops every rep of set 2 (same `rep_index` as set 1), and a saved session is
never updated afterwards.

**Set analysis.** Then run [migrations/20261129000000_set_analysis.sql](./migrations/20261129000000_set_analysis.sql)
(safe to re-run, no row is changed). After the reference curl and after every set, the app analyses the recording
and stores the result with the session, because the curves cannot be recomputed later without the raw EMG file:

- `exercise_set_analysis`: one row per analysed set, keyed `(session_id, set_type, set_index)` like the reps
  (`reference` / 1 is the healthy arm's curl). `analysis` is jsonb: `activation` holds 101-point curves in % MVC over
  0–100 % of the movement (`mean` and `sd` across the set's reps), `stability` the 0–100 score with the form
  penalties, CVs and clean-rep ratio it is made of, `velocity` the mean angular velocity and tempo, `reps` the
  per-rep values, and `v` the format version. Same read-only RLS as the other exercise tables.
- `save_exercise_session(p_session, p_reps, p_analysis)`: the third argument is optional, so an older app build
  keeps working. The two-argument function is dropped, because the API could not choose between the two.
- `get_exercise_sessions` returns `set_analysis` (`set_type`, `set_index`, `analysis`) with every session.

Apply it **before** installing an app build that records the analysis. Without it that build's uploads fail
("Exercise history isn't set up on the server yet") and the sessions stay "Saved on phone"; nothing is lost, and
they upload on the next sync once the file is applied. Sessions uploaded by an older build have no analysis.

**Raw recordings.** Then run
[migrations/20261130000000_session_recordings.sql](./migrations/20261130000000_session_recordings.sql) (safe to
re-run, no row is changed). The phone records one raw sensor file per START (the reference curl and every set) and
uploads them to Storage in the background. Storage alone does not say which session a file belongs to, so the
session now carries the ids of its files:

- `session_recordings`: one row per file, keyed `(session_id, recording_id)`, with `set_type` / `set_index` like the
  reps and the capture's `started_at`. The file is `recordings/<patient_id>/<recording_id>.getms`. Same read-only RLS
  as the other exercise tables. A row does not promise that the file is in Storage yet.
- `save_exercise_session(p_session, p_reps, p_analysis, p_recordings)`: the fourth argument is optional, so an older
  app build keeps working. The three-argument function is dropped, because the API could not choose between the two.
- `get_exercise_sessions` returns `raw_recordings` (`recording_id`, `set_type`, `set_index`, `started_at`) with every
  session.

The clinician's session page downloads these files on request ("Load raw EMG") and draws the signal over time with
the rep spans. Nothing is stored on the clinician's phone.

Apply it **before** installing an app build with the raw EMG viewer. Without it that build's uploads fail
("Exercise history isn't set up on the server yet") and the sessions stay "Saved on phone"; nothing is lost, and
they upload on the next sync once the file is applied. Sessions uploaded earlier have no linked files: a session is
saved once and never updated, so their raw files stay in Storage without a link.

**Healthy-arm reference.** Then run
[migrations/20261201000000_healthy_arm_reference.sql](./migrations/20261201000000_healthy_arm_reference.sql) (safe to
re-run, no existing row is changed). A patient measures the healthy arm once; every later session reuses it:

- `healthy_arm_references`: one row per patient with the healthy arm's calibration (`mvc_mv - baseline_mv` is the
  reference force, `rom_ref_deg_x10` the calibrated range), the reference `curl` and its `analysis`. Same read-only
  RLS as the exercise tables.
- `save_healthy_arm_reference(p_reference)` inserts and never updates: a saved reference cannot be overwritten. It
  always returns the stored one.
- `get_healthy_arm_reference(p_patient_id)` returns `reference` as `null` when the patient has none yet.

Patients with earlier sessions are not asked to calibrate again: the app takes the reference of their latest session
and saves it here. Without this file the app still works, but a new patient's reference only reaches another phone
once a session with it has been uploaded.

**Rehabilitation plans.** Then run
[migrations/20261202000000_rehab_plans_and_onboarding.sql](./migrations/20261202000000_rehab_plans_and_onboarding.sql)
(safe to re-run, no existing row is changed):

- `rehab_plans`: every version of a patient's plan (sessions per week, reps per session, clinician, assignment,
  `effective_from`). Rows are never updated or deleted, so a change never alters the goal of a past week. The weekly
  repetition target is calculated, not stored. A plan ends when the assignment it was written under ends.
- `save_rehab_plan(p_patient_id, p_sessions_per_week, p_reps_per_session)` is the only way to write one. It needs a
  verified clinician with an **active** assignment, and accepts 1-14 sessions and 1-50 reps.
  `get_rehab_plans(p_patient_id)` is for the patient and that clinician (`no_access` otherwise).
- `patient_onboarding`, with `get_my_onboarding()` and `complete_my_onboarding()`: who has finished or skipped the
  first-run walkthrough.
- `exercise_sessions.planned_reps`: the reps a session was planned with. `save_exercise_session` is the same function
  with this column added.

Weekly progress and streaks are not stored. The app calculates them from the sessions and the dated plans. Without this
file, patients get the default activity goal and clinicians see "Rehabilitation plans aren't set up on the server yet".
Sessions uploaded before it is applied have no `planned_reps`.

**Checking the rules** (SQL editor, replace the UUIDs). Each `set` simulates a signed-in user:

```sql
begin;
set local role authenticated;
-- as an unassigned (or removed) clinician: expect {"result": "no_access"} and 0 rows
set local request.jwt.claims = '{"sub": "<clinician-uuid>"}';
select public.get_exercise_sessions('<patient-uuid>');
select count(*) from public.exercise_sessions where patient_id = '<patient-uuid>';
rollback;
```

## Secrets rules

- Never commit the `service_role` / secret key or the database password. The app only uses the anon/publishable key; RLS is the protection.
- Share credentials through a team password manager, not the repo or chat.
