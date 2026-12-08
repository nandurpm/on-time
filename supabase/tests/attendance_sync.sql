-- Run against the dedicated test project as a database administrator.
-- Use a transaction and synthetic identities so no test records remain.
begin;
do $$
begin
  assert position('write_budget' in pg_get_functiondef(
    'ontime_private.write_change(uuid,text,text,bigint,jsonb)'::regprocedure
  )) > 0, 'The current writer must retain the write budget';
end $$;
insert into auth.users (id, aud, role, email) values
  ('789011e4-caa1-4bfd-b097-76c11abe44b1', 'authenticated', 'authenticated', 'ontime-test-a@example.invalid'),
  ('789011e4-caa1-4bfd-b097-76c11abe44b2', 'authenticated', 'authenticated', 'ontime-test-b@example.invalid'),
  ('789011e4-caa1-4bfd-b097-76c11abe44b3', 'authenticated', 'authenticated', 'ontime-test-c@example.invalid');
set local role authenticated;
select set_config('request.jwt.claim.sub', '789011e4-caa1-4bfd-b097-76c11abe44b1', true);
do $$
declare
  payload jsonb := '{"date":"2027-01-04","inAt":1799030700000}';
  current_revision bigint;
  attempt jsonb;
  action_at bigint := (extract(epoch from now()) * 1000)::bigint;
  action_month text := to_char(now() at time zone 'Asia/Kolkata', 'YYYY-MM');
  correction_id uuid;
begin
  attempt := public.ontime_write('c92f9c66-0524-40b6-aa28-d7c65d4dcaba', 'day', '2027-01-04', 0, payload);
  assert attempt->>'issue' is null, 'Initial punch failed';
  current_revision := (attempt->>'revision')::bigint;
  assert public.ontime_write('c92f9c66-0524-40b6-aa28-d7c65d4dcaba', 'day', '2027-01-04', 0, payload) = attempt,
    'Retry returned a different result';
  assert (select count(*) from public.attendance_changes) = 1, 'Retry duplicated the event';
  attempt := public.ontime_write(gen_random_uuid(), 'day', '2027-01-04', 0, payload || '{"inAt":1799030760000}');
  assert attempt->>'issue' = 'Another device changed this record', 'Expected stale edit to conflict';
  assert (select body from public.attendance_records where kind='day') = payload, 'Conflict overwrote the punch';
  assert (select count(*) from public.attendance_changes where issue is not null) = 1, 'Proposal was lost';

  for edit in 1..6 loop
    declare correction_id uuid := gen_random_uuid();
    begin
      payload := payload || jsonb_build_object('inAt', 1799030700000 + edit * 60000);
      attempt := public.ontime_write(correction_id, 'correction', correction_id::text, current_revision,
        jsonb_build_object('date', '2027-01-04', 'day', payload, 'at', action_at,
          'actionMonth', action_month, 'reason', 'Synthetic attendance test'));
      if edit <= 5 then
        assert attempt->>'issue' is null, 'Eligible correction was rejected';
        current_revision := (attempt->>'revision')::bigint;
      else
        assert attempt->>'issue' = 'Monthly correction limit reached', 'Sixth correction was accepted';
      end if;
    end;
  end loop;
  assert (select count(*) from public.attendance_records where kind='correction') = 5, 'Correction count mismatch';
  assert (select count(*) from public.attendance_records where kind='correction'
    and body->>'serverActionMonth'=to_char(now() at time zone 'Asia/Kolkata','YYYY-MM')) = 5,
    'Accepted corrections were not assigned a server-trusted quota month';
  correction_id := gen_random_uuid();
  attempt := public.ontime_write(correction_id, 'correction', correction_id::text, current_revision,
    jsonb_build_object('date', '2027-01-04',
      'day', (select body from public.attendance_records where user_id=auth.uid()
        and kind='day' and record_key='2027-01-04'),
      'at', (extract(epoch from timestamptz '2020-01-01 12:00:00+00') * 1000)::bigint,
      'actionMonth', '2020-01', 'reason', 'Backdated quota test'));
  assert attempt->>'issue' = 'Monthly correction limit reached',
    'Backdated correction bypassed the server-side monthly cap';
end $$;
select set_config('request.jwt.claim.sub', '789011e4-caa1-4bfd-b097-76c11abe44b2', true);
do $$
begin
  assert (select count(*) from public.attendance_records) = 0, 'Other user could read attendance';
  assert (select count(*) from public.attendance_changes) = 0, 'Other user could read audit history';
end $$;
-- The correction month changes at midnight India time, even when the session
-- or an Android device's work timezone is still in the previous calendar month.
set local time zone 'America/Los_Angeles';
select set_config('request.jwt.claim.sub', '789011e4-caa1-4bfd-b097-76c11abe44b3', true);
do $$
declare
  date_key text := '2020-12-30';
  stamp bigint := (extract(epoch from timestamptz '2020-12-30 02:45:00+00') * 1000)::bigint;
  before_at bigint := (extract(epoch from timestamptz '2020-12-31 18:29:59.999+00') * 1000)::bigint;
  after_at bigint := (extract(epoch from timestamptz '2020-12-31 18:30:00+00') * 1000)::bigint;
  attempt jsonb;
  rev bigint;
  correction_id uuid;
  payload jsonb;
begin
  attempt := public.ontime_write(gen_random_uuid(), 'day', date_key, 0,
    jsonb_build_object('date', date_key, 'inAt', stamp));
  assert attempt->>'issue' is null, 'Boundary setup failed';
  rev := (attempt->>'revision')::bigint;
  for n in 0..1 loop
    correction_id := gen_random_uuid();
    payload := jsonb_build_object('date', date_key,
      'day', jsonb_build_object('date', date_key, 'inAt', stamp + (n + 1) * 60000),
      'at', case when n = 0 then before_at else after_at end,
      'actionMonth', case when n = 0 then '2020-12' else '2021-01' end,
      'reason', 'Synthetic month boundary');
    if n = 1 then
      begin
        perform public.ontime_write(gen_random_uuid(), 'correction', gen_random_uuid()::text, rev,
          payload || '{"actionMonth":"2020-12"}');
        assert false, 'Server accepted the uncrossed work-timezone month';
      exception when raise_exception then
        assert sqlerrm = 'Invalid correction metadata', 'Unexpected metadata error';
      end;
    end if;
    attempt := public.ontime_write(correction_id, 'correction', correction_id::text, rev, payload);
    assert attempt->>'issue' is null, 'Correct India-time month unexpectedly rejected';
    rev := (attempt->>'revision')::bigint;
  end loop;
  assert (select count(*) from public.attendance_records where kind='correction'
    and body->>'actionMonth'='2020-12') = 1, 'Previous month action metadata was not retained';
  assert (select count(*) from public.attendance_records where kind='correction'
    and body->>'actionMonth'='2021-01') = 1, 'First correction after rollover was not saved';
end $$;
select 'passed: isolation, retry, conflict preservation, server-trusted correction quota and India-time rollover' as result;
rollback;
