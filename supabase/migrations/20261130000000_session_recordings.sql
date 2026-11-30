-- ReBand: which raw sensor file belongs to which set of a session.
--
-- Requires 20261118000000_exercise_sessions.sql, 20261126000000_exercise_sets.sql and
-- 20261129000000_set_analysis.sql.
-- Apply it BEFORE installing an app build with the clinician's raw EMG viewer. That build sends
-- p_recordings to save_exercise_session(); the previous function has no such argument, so every
-- upload fails with "function not found" and the sessions stay on the phone ("Saved on phone",
-- Settings shows "Exercise history isn't set up on the server yet"). Nothing is lost: they upload
-- on the next sync once this file is applied.
-- Safe to re-run. No existing row is changed; sessions saved earlier have no linked files (their
-- raw files are still in Storage, but nothing says which session they belong to).
--
-- Security model is unchanged: SELECT-only RLS, save_exercise_session() is the only write path,
-- it inserts and never updates or deletes. The files themselves stay protected by the Storage
-- policies (owner, or recordings_select_assigned_clinician): this table only holds their ids.

-------------------------------------------------------------------------------
-- 1. Table
-------------------------------------------------------------------------------
-- One row per raw file of a session. The file is `recordings/<patient_id>/<recording_id>.getms`
-- in Storage (Android_app/OFFLINE_RECORDINGS.md). The app records one file per START: set_type
-- 'reference' / set_index 1 is the healthy arm's reference curl, 'exercise' / set_index N an
-- exercising-arm set. A row does not promise that the file exists: the phone uploads files in the
-- background, after the session.
create table if not exists public.session_recordings (
  session_id uuid not null references public.exercise_sessions (id) on delete cascade,
  recording_id uuid not null,
  patient_id uuid not null references public.profiles (id) on delete cascade,
  set_type text not null check (set_type in ('reference', 'exercise')),
  set_index int not null default 1 check (set_index >= 1),
  started_at timestamptz,
  primary key (session_id, recording_id)
);
create index if not exists session_recordings_patient on public.session_recordings (patient_id);

-------------------------------------------------------------------------------
-- 2. Row Level Security: read-only for clients
-------------------------------------------------------------------------------
alter table public.session_recordings enable row level security;

revoke all on public.session_recordings from anon, authenticated;
grant select on public.session_recordings to authenticated;

drop policy if exists "session_recordings_select_owner_or_clinician" on public.session_recordings;
create policy "session_recordings_select_owner_or_clinician" on public.session_recordings
  for select to authenticated
  using (patient_id = auth.uid() or private.clinician_can_view_patient(patient_id));

-------------------------------------------------------------------------------
-- 3. Functions
-------------------------------------------------------------------------------

-- save_exercise_session(session, reps, analysis, recordings): as before, plus one
-- session_recordings row per element of p_recordings:
-- {"recording_id", "set_type", "set_index", "started_at"}. p_recordings is optional, so an older
-- app build that does not send it keeps working.
-- The three-argument function is dropped rather than kept next to this one: with both present,
-- a call without p_recordings would match either and the API could not choose.
-- result: saved | already_saved
drop function if exists public.save_exercise_session(jsonb, jsonb, jsonb);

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
    sets_planned, sets_completed,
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

-- get_exercise_sessions(patient): as before. Every session object now also carries
-- "raw_recordings": [{"recording_id", "set_type", "set_index", "started_at"}], the reference curl
-- first and then the sets in order; [] when it has none.
-- result: ok (with sessions) | no_access
create or replace function public.get_exercise_sessions(p_patient_id uuid)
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
  return jsonb_build_object(
    'result', 'ok',
    'sessions', (
      select coalesce(jsonb_agg(
        to_jsonb(s) - 'patient_id' - 'uploaded_at' || jsonb_build_object(
          'reps', (
            select coalesce(jsonb_agg(to_jsonb(r) - 'patient_id' - 'session_id'
              order by r.set_type, r.set_index, r.rep_index), '[]'::jsonb)
            from public.exercise_reps r where r.session_id = s.id
          ),
          'set_analysis', (
            select coalesce(jsonb_agg(
              jsonb_build_object('set_type', a.set_type, 'set_index', a.set_index, 'analysis', a.analysis)
              order by a.set_type, a.set_index), '[]'::jsonb)
            from public.exercise_set_analysis a where a.session_id = s.id
          ),
          'raw_recordings', (
            select coalesce(jsonb_agg(
              jsonb_build_object('recording_id', f.recording_id, 'set_type', f.set_type,
                'set_index', f.set_index, 'started_at', f.started_at)
              order by (f.set_type <> 'reference'), f.set_index, f.started_at), '[]'::jsonb)
            from public.session_recordings f where f.session_id = s.id
          )
        ) order by coalesce(s.started_at, s.created_at) desc), '[]'::jsonb)
      from public.exercise_sessions s
      where s.patient_id = p_patient_id
    )
  );
end;
$$;

revoke all on function public.save_exercise_session(jsonb, jsonb, jsonb, jsonb) from public, anon;
revoke all on function public.get_exercise_sessions(uuid) from public, anon;
grant execute on function public.save_exercise_session(jsonb, jsonb, jsonb, jsonb) to authenticated;
grant execute on function public.get_exercise_sessions(uuid) to authenticated;

-- The function's argument list changed: make the API see it without waiting for its next reload.
notify pgrst, 'reload schema';
