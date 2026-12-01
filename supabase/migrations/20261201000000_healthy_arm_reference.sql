-- ReBand: one permanent healthy-arm reference per patient.
--
-- Requires setup.sql, 20261116000000_clinician_patient_pairing.sql and
-- 20261118000000_exercise_sessions.sql.
-- Additive only: no existing table, row, policy or function is changed. Safe to re-run.
-- Without it the app keeps working: the reference stays on the phone (and in every uploaded
-- session) and uploads on the next sync once this file is applied.
--
-- Security model is the same as for exercise sessions: patient_id comes from auth.uid(), clients
-- have read-only RLS access, and the only write path inserts and never updates or deletes, so a
-- saved reference cannot be overwritten. Clinicians read through clinician_can_view_patient().
--
-- Units follow the firmware: *_x10 columns are tenths of a degree, *_mv millivolts.

-------------------------------------------------------------------------------
-- 1. Table
-------------------------------------------------------------------------------
create table if not exists public.healthy_arm_references (
  patient_id uuid primary key references public.profiles (id) on delete cascade,
  arm text not null check (arm in ('left', 'right')),
  -- calibration of the healthy arm; the reference force is mvc_mv - baseline_mv
  rom_ref_deg_x10 int not null check (rom_ref_deg_x10 > 0),
  mvc_mv int not null,
  baseline_mv int not null check (baseline_mv >= 0),
  -- the reference curl: same keys as one element of save_exercise_session's p_reps
  curl jsonb not null check (jsonb_typeof(curl) = 'object'),
  -- its stored analysis, when there is one (same format as exercise_set_analysis.analysis)
  analysis jsonb check (analysis is null or jsonb_typeof(analysis) = 'object'),
  captured_at timestamptz not null,
  created_at timestamptz not null default now(),
  constraint healthy_arm_force_positive check (mvc_mv > baseline_mv),
  constraint healthy_arm_curl_valid check (
    coalesce((curl ->> 'rom_deg_x10')::int, 0) > 0 and coalesce((curl ->> 'duration_ms')::int, 0) > 0
  )
);

-------------------------------------------------------------------------------
-- 2. Row Level Security: read-only for clients
-------------------------------------------------------------------------------
alter table public.healthy_arm_references enable row level security;

revoke all on public.healthy_arm_references from anon, authenticated;
grant select on public.healthy_arm_references to authenticated;

drop policy if exists "healthy_arm_references_select_owner_or_clinician" on public.healthy_arm_references;
create policy "healthy_arm_references_select_owner_or_clinician" on public.healthy_arm_references
  for select to authenticated
  using (patient_id = auth.uid() or private.clinician_can_view_patient(patient_id));

-------------------------------------------------------------------------------
-- 3. Functions
-------------------------------------------------------------------------------

-- save_healthy_arm_reference(reference): stores the signed-in patient's reference once. A patient
-- who already has one keeps it. Always returns the stored reference.
-- result: saved | already_saved
create or replace function public.save_healthy_arm_reference(p_reference jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  uid uuid := private.require_patient();
  inserted int;
begin
  if p_reference is null or octet_length(p_reference::text) > 200000 then
    raise exception 'invalid_reference' using errcode = '22023';
  end if;

  insert into public.healthy_arm_references (
    patient_id, arm, rom_ref_deg_x10, mvc_mv, baseline_mv, curl, analysis, captured_at
  ) values (
    uid,
    p_reference ->> 'arm',
    (p_reference ->> 'rom_ref_deg_x10')::int,
    (p_reference ->> 'mvc_mv')::int,
    (p_reference ->> 'baseline_mv')::int,
    p_reference -> 'curl',
    nullif(p_reference -> 'analysis', 'null'::jsonb),
    (p_reference ->> 'captured_at')::timestamptz
  )
  on conflict (patient_id) do nothing;
  get diagnostics inserted = row_count;

  return jsonb_build_object(
    'result', case when inserted > 0 then 'saved' else 'already_saved' end,
    'reference', (
      select to_jsonb(h) - 'patient_id' - 'created_at'
      from public.healthy_arm_references h where h.patient_id = uid
    )
  );
end;
$$;

-- get_healthy_arm_reference(patient): the patient's own reference, or an actively assigned
-- verified clinician's read-only view of it. "reference" is null when there is none yet.
-- result: ok | no_access
create or replace function public.get_healthy_arm_reference(p_patient_id uuid)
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
    'reference', (
      select to_jsonb(h) - 'patient_id' - 'created_at'
      from public.healthy_arm_references h where h.patient_id = p_patient_id
    )
  );
end;
$$;

revoke all on function public.save_healthy_arm_reference(jsonb) from public, anon;
revoke all on function public.get_healthy_arm_reference(uuid) from public, anon;
grant execute on function public.save_healthy_arm_reference(jsonb) to authenticated;
grant execute on function public.get_healthy_arm_reference(uuid) to authenticated;

-- Make the API see the new functions without waiting for its next reload.
notify pgrst, 'reload schema';
