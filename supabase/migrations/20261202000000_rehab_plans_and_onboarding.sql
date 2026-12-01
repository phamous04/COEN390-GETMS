-- ReBand: clinician-prescribed rehabilitation plans, and whether a patient has seen the walkthrough.
--
-- Requires setup.sql and every earlier file in this folder.
-- Additive only: no existing row, table or policy is changed or dropped. exercise_sessions gets
-- one new nullable column, and save_exercise_session() is replaced by the same function with that
-- column added (same arguments, so every app build keeps working). Safe to re-run.
-- Without it the app keeps working: patients get the default activity goal, the walkthrough is
-- remembered on the phone only, and clinicians are told that plans are not set up yet.
--
-- Security model (same as the exercise tables):
--   * Clients have read-only RLS access. Plans are only written by save_rehab_plan(), which needs
--     a verified clinician with an ACTIVE assignment to that patient. There is no function with
--     which a patient could write one.
--   * clinician_id always comes from auth.uid().
--   * Plans are never updated or deleted: a change is a new row, dated by the server's clock. A
--     later prescription therefore cannot rewrite which goal applied in a past week.
--   * A plan ends with the assignment it was written under (ended_at below). Nothing is deleted.

-------------------------------------------------------------------------------
-- 1. Tables
-------------------------------------------------------------------------------
-- The plan in force is the patient's latest row, unless its assignment has ended. The weekly
-- repetition target is sessions_per_week * reps_per_session and is not stored.
-- The limits are technical, not clinical: 50 reps are 10 of the wearable's 5-rep sets.
create table if not exists public.rehab_plans (
  id uuid primary key default gen_random_uuid(),
  patient_id uuid not null references public.profiles (id) on delete cascade,
  clinician_id uuid references public.profiles (id) on delete set null,
  assignment_id uuid references public.patient_clinician_assignments (id) on delete set null,
  sessions_per_week int not null check (sessions_per_week between 1 and 14),
  reps_per_session int not null check (reps_per_session between 1 and 50),
  effective_from timestamptz not null default now()
);
create index if not exists rehab_plans_patient_time on public.rehab_plans (patient_id, effective_from desc);

-- One row per patient who finished or skipped the first-run walkthrough.
create table if not exists public.patient_onboarding (
  patient_id uuid primary key references public.profiles (id) on delete cascade,
  completed_at timestamptz not null default now()
);

-- Reps the session was planned with, when it followed a plan. The last set of such a session can
-- be shorter than the wearable's own target, so sets_planned * target_reps would be too many.
alter table public.exercise_sessions
  add column if not exists planned_reps int check (planned_reps is null or planned_reps > 0);

-------------------------------------------------------------------------------
-- 2. Row Level Security: read-only for clients
-------------------------------------------------------------------------------
alter table public.rehab_plans enable row level security;
alter table public.patient_onboarding enable row level security;

revoke all on public.rehab_plans from anon, authenticated;
revoke all on public.patient_onboarding from anon, authenticated;
grant select on public.rehab_plans to authenticated;
grant select on public.patient_onboarding to authenticated;

drop policy if exists "rehab_plans_select_owner_or_clinician" on public.rehab_plans;
create policy "rehab_plans_select_owner_or_clinician" on public.rehab_plans
  for select to authenticated
  using (patient_id = auth.uid() or private.clinician_can_view_patient(patient_id));

drop policy if exists "patient_onboarding_select_own" on public.patient_onboarding;
create policy "patient_onboarding_select_own" on public.patient_onboarding
  for select to authenticated
  using (patient_id = auth.uid());

-------------------------------------------------------------------------------
-- 3. Rehabilitation plans
-------------------------------------------------------------------------------

-- Every plan of a patient, newest first. Callers check access first. The clinician's name is only
-- given to the patient and to the clinician who wrote the plan.
create or replace function private.rehab_plans_json(p_patient uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(jsonb_agg(jsonb_build_object(
      'id', r.id,
      'sessions_per_week', r.sessions_per_week,
      'reps_per_session', r.reps_per_session,
      'effective_from', r.effective_from,
      -- An assignment only disappears with the clinician's account: such a plan is over too.
      'ended_at', case when a.id is null then r.effective_from else a.revoked_at end,
      'clinician_name', case
        when r.clinician_id is not null and auth.uid() in (p_patient, r.clinician_id)
        then private.display_name(r.clinician_id) end
    ) order by r.effective_from desc, r.id), '[]'::jsonb)
  from public.rehab_plans r
  left join public.patient_clinician_assignments a on a.id = r.assignment_id
  where r.patient_id = p_patient;
$$;

-- get_rehab_plans(patient): the patient's own plans, or an actively assigned verified clinician's
-- view of them.
-- result: ok (with plans) | no_access
create or replace function public.get_rehab_plans(p_patient_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  uid uuid := private.require_user();
begin
  if p_patient_id is distinct from uid and not private.clinician_can_view_patient(p_patient_id) then
    return jsonb_build_object('result', 'no_access');
  end if;
  return jsonb_build_object('result', 'ok', 'plans', private.rehab_plans_json(p_patient_id));
end;
$$;

-- save_rehab_plan(patient, sessions, reps): the assigned clinician prescribes a plan. It applies
-- from now on. Saving the values already in force adds nothing, so a retry is harmless.
-- result: ok (with plans) | no_access
create or replace function public.save_rehab_plan(
  p_patient_id uuid,
  p_sessions_per_week int,
  p_reps_per_session int
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  uid uuid := private.require_verified_clinician();
  active_assignment uuid;
  latest public.rehab_plans;
begin
  if p_sessions_per_week is null or p_sessions_per_week not between 1 and 14
    or p_reps_per_session is null or p_reps_per_session not between 1 and 50 then
    raise exception 'invalid_plan' using errcode = '22023';
  end if;

  -- Same lock as every pairing change, so access cannot end between the check and the insert.
  perform 1 from public.profiles where id = p_patient_id for update;
  select a.id into active_assignment
  from public.patient_clinician_assignments a
  where a.clinician_id = uid and a.patient_id = p_patient_id and a.status = 'active';
  if active_assignment is null then
    return jsonb_build_object('result', 'no_access');
  end if;

  select * into latest from public.rehab_plans
  where patient_id = p_patient_id
  order by effective_from desc, id
  limit 1;
  if latest.id is null
    or latest.assignment_id is distinct from active_assignment
    or latest.sessions_per_week <> p_sessions_per_week
    or latest.reps_per_session <> p_reps_per_session then
    -- clock_timestamp(): now() is the start of this call, which may have waited for the lock.
    insert into public.rehab_plans
      (patient_id, clinician_id, assignment_id, sessions_per_week, reps_per_session, effective_from)
    values
      (p_patient_id, uid, active_assignment, p_sessions_per_week, p_reps_per_session, clock_timestamp());
  end if;

  return jsonb_build_object('result', 'ok', 'plans', private.rehab_plans_json(p_patient_id));
end;
$$;

-------------------------------------------------------------------------------
-- 4. Walkthrough
-------------------------------------------------------------------------------

-- Whether the signed-in user has finished (or skipped) the walkthrough, on any phone.
create or replace function public.get_my_onboarding()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  uid uuid := private.require_user();
begin
  return jsonb_build_object(
    'completed_at', (select o.completed_at from public.patient_onboarding o where o.patient_id = uid)
  );
end;
$$;

-- Records it for the signed-in patient. Repeating it changes nothing.
create or replace function public.complete_my_onboarding()
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  uid uuid := private.require_patient();
begin
  insert into public.patient_onboarding (patient_id) values (uid) on conflict (patient_id) do nothing;
  return jsonb_build_object('result', 'ok');
end;
$$;

-------------------------------------------------------------------------------
-- 5. Sessions: planned_reps
-------------------------------------------------------------------------------

-- save_exercise_session(): exactly the function of 20261130000000_session_recordings.sql, plus
-- planned_reps. get_exercise_sessions() returns every column of the session, so it needs no change.
-- result: saved | already_saved
create or replace function public.save_exercise_session(
  p_session jsonb,
  p_reps jsonb,
  p_analysis jsonb default '[]'::jsonb,
  p_recordings jsonb default '[]'::jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  uid uuid := private.require_patient();
  sid uuid := (p_session ->> 'id')::uuid;
  owner uuid;
begin
  if sid is null then
    raise exception 'invalid_session' using errcode = '22023';
  end if;
  if jsonb_typeof(coalesce(p_reps, '[]'::jsonb)) <> 'array' or jsonb_array_length(coalesce(p_reps, '[]'::jsonb)) > 1000 then
    raise exception 'invalid_reps' using errcode = '22023';
  end if;
  if jsonb_typeof(coalesce(p_analysis, '[]'::jsonb)) <> 'array' then
    raise exception 'invalid_analysis' using errcode = '22023';
  end if;
  -- A set analysis is a few kB; this only keeps the write path from storing arbitrary amounts.
  if jsonb_array_length(coalesce(p_analysis, '[]'::jsonb)) > 50
    or octet_length(coalesce(p_analysis, '[]'::jsonb)::text) > 1000000 then
    raise exception 'invalid_analysis' using errcode = '22023';
  end if;
  if jsonb_typeof(coalesce(p_recordings, '[]'::jsonb)) <> 'array' then
    raise exception 'invalid_recordings' using errcode = '22023';
  end if;
  -- One file per START: the reference curl and a few sets.
  if jsonb_array_length(coalesce(p_recordings, '[]'::jsonb)) > 50 then
    raise exception 'invalid_recordings' using errcode = '22023';
  end if;

  select patient_id into owner from public.exercise_sessions where id = sid;
  if found then
    if owner <> uid then
      raise exception 'not_owner' using errcode = '42501';
    end if;
    return jsonb_build_object('result', 'already_saved');
  end if;

  insert into public.exercise_sessions (
    id, patient_id, exercise_type, exercising_arm, reference_arm, status,
    created_at, started_at, ended_at, duration_ms, rep_count, clean_rep_count, target_reps,
    sets_planned, sets_completed, planned_reps,
    reference_captured_at, reference_rom_ref_deg_x10, reference_mvc_mv, reference_baseline_mv,
    exercise_rom_ref_deg_x10, exercise_mvc_mv, exercise_baseline_mv,
    firmware_version, device_name, emg_packets_received, emg_packets_lost, device_error_flags,
    interruption_reason
  ) values (
    sid, uid,
    p_session ->> 'exercise_type',
    p_session ->> 'exercising_arm',
    p_session ->> 'reference_arm',
    p_session ->> 'status',
    (p_session ->> 'created_at')::timestamptz,
    (p_session ->> 'started_at')::timestamptz,
    (p_session ->> 'ended_at')::timestamptz,
    (p_session ->> 'duration_ms')::bigint,
    coalesce((p_session ->> 'rep_count')::int, 0),
    coalesce((p_session ->> 'clean_rep_count')::int, 0),
    coalesce((p_session ->> 'target_reps')::int, 0),
    coalesce((p_session ->> 'sets_planned')::int, 1),
    coalesce((p_session ->> 'sets_completed')::int,
      case when p_session ->> 'status' = 'completed' then 1 else 0 end),
    (p_session ->> 'planned_reps')::int,
    (p_session ->> 'reference_captured_at')::timestamptz,
    (p_session ->> 'reference_rom_ref_deg_x10')::int,
    (p_session ->> 'reference_mvc_mv')::int,
    (p_session ->> 'reference_baseline_mv')::int,
    (p_session ->> 'exercise_rom_ref_deg_x10')::int,
    (p_session ->> 'exercise_mvc_mv')::int,
    (p_session ->> 'exercise_baseline_mv')::int,
    (p_session ->> 'firmware_version')::int,
    left(p_session ->> 'device_name', 64),
    coalesce((p_session ->> 'emg_packets_received')::bigint, 0),
    coalesce((p_session ->> 'emg_packets_lost')::bigint, 0),
    coalesce((p_session ->> 'device_error_flags')::int, 0),
    left(p_session ->> 'interruption_reason', 200)
  );

  insert into public.exercise_reps (
    session_id, patient_id, set_type, set_index, rep_index, start_ms, duration_ms, rom_deg_x10,
    peak_activation_pct_mvc_x10, mean_activation_pct_mvc_x10, twist_deg, swing_deg, plane_deg, flags
  )
  select sid, uid,
    r ->> 'set_type',
    coalesce((r ->> 'set_index')::int, 1),
    (r ->> 'rep_index')::int,
    (r ->> 'start_ms')::bigint,
    (r ->> 'duration_ms')::int,
    (r ->> 'rom_deg_x10')::int,
    (r ->> 'peak_activation_pct_mvc_x10')::int,
    (r ->> 'mean_activation_pct_mvc_x10')::int,
    (r ->> 'twist_deg')::int,
    (r ->> 'swing_deg')::int,
    (r ->> 'plane_deg')::int,
    (r ->> 'flags')::int
  from jsonb_array_elements(coalesce(p_reps, '[]'::jsonb)) as r
  on conflict do nothing;

  insert into public.exercise_set_analysis (session_id, patient_id, set_type, set_index, analysis)
  select sid, uid,
    a ->> 'set_type',
    coalesce((a ->> 'set_index')::int, 1),
    a -> 'analysis'
  from jsonb_array_elements(coalesce(p_analysis, '[]'::jsonb)) as a
  where jsonb_typeof(a -> 'analysis') = 'object'
  on conflict do nothing;

  insert into public.session_recordings (session_id, recording_id, patient_id, set_type, set_index, started_at)
  select sid,
    (f ->> 'recording_id')::uuid,
    uid,
    f ->> 'set_type',
    coalesce((f ->> 'set_index')::int, 1),
    (f ->> 'started_at')::timestamptz
  from jsonb_array_elements(coalesce(p_recordings, '[]'::jsonb)) as f
  where f ->> 'recording_id' is not null
  on conflict do nothing;

  return jsonb_build_object('result', 'saved');
end;
$$;

-------------------------------------------------------------------------------
-- 6. Function privileges: signed-in users only. The private helper stays ungranted.
-------------------------------------------------------------------------------
revoke all on function private.rehab_plans_json(uuid) from public, anon, authenticated;
revoke all on function public.get_rehab_plans(uuid) from public, anon;
revoke all on function public.save_rehab_plan(uuid, int, int) from public, anon;
revoke all on function public.get_my_onboarding() from public, anon;
revoke all on function public.complete_my_onboarding() from public, anon;
revoke all on function public.save_exercise_session(jsonb, jsonb, jsonb, jsonb) from public, anon;
grant execute on function public.get_rehab_plans(uuid) to authenticated;
grant execute on function public.save_rehab_plan(uuid, int, int) to authenticated;
grant execute on function public.get_my_onboarding() to authenticated;
grant execute on function public.complete_my_onboarding() to authenticated;
grant execute on function public.save_exercise_session(jsonb, jsonb, jsonb, jsonb) to authenticated;

-- Make the API see the new functions without waiting for its next reload.
notify pgrst, 'reload schema';
